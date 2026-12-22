package co.za.kasihub.Service.implementation;

import co.za.kasihub.DTO.LocationSuggestionDto;
import co.za.kasihub.Exception.GeocodingUnavailableException;
import co.za.kasihub.Service.ILocationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class LocationService implements ILocationService {

    public static final int DEFAULT_LIMIT = 6;
    public static final int MAX_LIMIT = 10;
    private static final int MIN_QUERY_LENGTH = 2;
    private static final int MAX_QUERY_LENGTH = 200;
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final int MAX_CACHE_ENTRIES = 250;
    private static final Pattern LEADING_HOUSE_NUMBER = Pattern.compile(
            "^(?:(?:stand|erf|lot|plot|unit|flat|no\\.?)\\s+)?\\d+[a-zA-Z]?(?:\\s*[-/]\\s*\\d+[a-zA-Z]?)?(?:\\s*,\\s*|\\s+)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TRAILING_SA_POSTAL_CODE = Pattern.compile("(?:,\\s*|\\s+)\\d{4}$");
    private static final Pattern MULTIPLE_SPACES = Pattern.compile("\\s+");

    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_OF_MAPS =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String baseUrl;
    private final String countryCode;
    private final Map<String, CacheEntry> searchCache = new ConcurrentHashMap<>();
    private final Map<String, ReverseCacheEntry> reverseCache = new ConcurrentHashMap<>();

    public LocationService(
            @Value("${kasihub.geocoding.base-url:https://nominatim.openstreetmap.org}") String baseUrl,
            @Value("${kasihub.geocoding.user-agent:KasiHub/1.0 (co.za.kasihub)}") String userAgent,
            @Value("${kasihub.geocoding.country-code:za}") String countryCode
    ) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.countryCode = (countryCode == null || countryCode.isBlank()) ? "za" : countryCode.trim().toLowerCase();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(6));

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT_LANGUAGE, "en-ZA,en;q=0.9")
                .build();
    }

    @Override
    public List<LocationSuggestionDto> searchLocations(String rawQuery, int limit) {
        String query = normalizeQuery(rawQuery);
        if (query.length() < MIN_QUERY_LENGTH) {
            throw new IllegalArgumentException("Please enter at least 2 characters to search for a street or area.");
        }
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("Location search query must not exceed 200 characters.");
        }

        int safeLimit = Math.max(1, Math.min(limit <= 0 ? DEFAULT_LIMIT : limit, MAX_LIMIT));
        String cacheKey = query.toLowerCase(Locale.ROOT) + "|" + safeLimit;

        CacheEntry cached = searchCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.results();
        }

        List<LocationSuggestionDto> mapped = List.of();
        for (String candidateQuery : buildSearchCandidates(query)) {
            List<Map<String, Object>> rawResults = executeSearchRequest(candidateQuery, safeLimit);
            mapped = mapAndDeduplicate(rawResults);
            if (!mapped.isEmpty()) {
                break;
            }
        }

        cacheResult(cacheKey, mapped);
        return mapped;
    }

    private List<Map<String, Object>> executeSearchRequest(String query, int safeLimit) {
        // Build a java.net.URI so RestClient does not re-encode already-encoded %20 / %2C sequences
        URI uri = UriComponentsBuilder.fromUriString(baseUrl + "/search")
                .queryParam("q", "{q}")
                .queryParam("format", "jsonv2")
                .queryParam("addressdetails", 1)
                .queryParam("countrycodes", countryCode)
                .queryParam("limit", safeLimit)
                .buildAndExpand(Map.of("q", query))
                .encode()
                .toUri();

        try {
            return restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(LIST_OF_MAPS);
        } catch (RestClientException ex) {
            throw new GeocodingUnavailableException(
                    "Location search is temporarily unavailable. Please try again shortly.",
                    ex
            );
        }
    }

    static List<String> buildSearchCandidates(String normalizedQuery) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        candidates.add(normalizedQuery);

        // Fallback 1: remove trailing 4-digit SA postal code (OSM township postcodes frequently differ)
        String withoutPostal = normalizeQuery(TRAILING_SA_POSTAL_CODE.matcher(normalizedQuery).replaceFirst(""));
        if (withoutPostal.length() >= MIN_QUERY_LENGTH) {
            candidates.add(withoutPostal);
        }

        // Fallback 2: remove leading house/stand number + postal code -> "Street Name, Suburb"
        String withoutHouseAndPostal = normalizeQuery(LEADING_HOUSE_NUMBER.matcher(withoutPostal).replaceFirst(""));
        if (withoutHouseAndPostal.length() >= MIN_QUERY_LENGTH) {
            candidates.add(withoutHouseAndPostal);
        }

        // Fallback 3: if comma-separated and street isn't indexed in OSM yet, try suburb/town portion
        int firstComma = withoutHouseAndPostal.indexOf(',');
        if (firstComma > 0) {
            String areaOnly = normalizeQuery(withoutHouseAndPostal.substring(firstComma + 1));
            if (areaOnly.length() >= MIN_QUERY_LENGTH) {
                candidates.add(areaOnly);
            }
        }

        return new ArrayList<>(candidates);
    }

    private static String normalizeQuery(String raw) {
        if (raw == null) return "";
        String trimmed = MULTIPLE_SPACES.matcher(raw.trim()).replaceAll(" ");
        return trimmed.replaceAll("^,+|,+$", "").trim();
    }

    @Override
    public LocationSuggestionDto reverseGeocode(double latitude, double longitude) {
        if (Double.isNaN(latitude) || Double.isInfinite(latitude) || latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Latitude must be between -90.0 and 90.0");
        }
        if (Double.isNaN(longitude) || Double.isInfinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Longitude must be between -180.0 and 180.0");
        }

        String reverseCacheKey = String.format(Locale.ROOT, "%.4f,%.4f", latitude, longitude);
        ReverseCacheEntry cached = reverseCache.get(reverseCacheKey);
        if (cached != null && !cached.isExpired()) {
            return copyWithCoordinates(cached.result(), latitude, longitude);
        }

        URI uri = UriComponentsBuilder.fromUriString(baseUrl + "/reverse")
                .queryParam("lat", latitude)
                .queryParam("lon", longitude)
                .queryParam("format", "jsonv2")
                .queryParam("addressdetails", 1)
                .queryParam("zoom", 18)
                .build()
                .encode()
                .toUri();

        Map<String, Object> rawResult;
        try {
            rawResult = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientException ex) {
            throw new GeocodingUnavailableException(
                    "Unable to resolve address for your current location right now.",
                    ex
            );
        }

        LocationSuggestionDto mapped = mapSingleResult(rawResult);
        if (mapped == null) {
            LocationSuggestionDto fallback = LocationSuggestionDto.builder()
                    .placeId("gps-" + reverseCacheKey)
                    .streetAddress(null)
                    .areaContext("South Africa")
                    .formattedAddress("Current Location")
                    .country("South Africa")
                    .hasStreetAddress(false)
                    .latitude(latitude)
                    .longitude(longitude)
                    .build();
            cacheReverseResult(reverseCacheKey, fallback);
            return fallback;
        }
        // Always preserve exact device GPS coordinates so nearby search uses true coordinates
        LocationSuggestionDto resolved = copyWithCoordinates(mapped, latitude, longitude);
        cacheReverseResult(reverseCacheKey, resolved);
        return resolved;
    }

    List<LocationSuggestionDto> mapAndDeduplicate(List<Map<String, Object>> rawResults) {
        if (rawResults == null || rawResults.isEmpty()) {
            return List.of();
        }

        List<LocationSuggestionDto> suggestions = new ArrayList<>();
        Set<String> seenFormatted = new HashSet<>();

        for (Map<String, Object> entry : rawResults) {
            LocationSuggestionDto dto = mapSingleResult(entry);
            if (dto == null) continue;

            String dedupeKey = dto.getFormattedAddress().toLowerCase(Locale.ROOT);
            if (seenFormatted.add(dedupeKey)) {
                suggestions.add(dto);
            }
        }
        return suggestions;
    }

    @SuppressWarnings("unchecked")
    LocationSuggestionDto mapSingleResult(Map<String, Object> entry) {
        if (entry == null || entry.isEmpty()) return null;

        Double lat = parseDouble(entry.get("lat"));
        Double lon = parseDouble(entry.get("lon"));
        if (lat == null || lon == null) return null;

        Map<String, Object> address = entry.get("address") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Collections.emptyMap();

        String houseNumber = firstNonBlank(address, "house_number");
        String road = firstNonBlank(address, "road", "pedestrian", "footway", "path");
        String suburb = firstNonBlank(address, "suburb", "neighbourhood", "quarter", "residential", "city_district", "hamlet");
        String city = firstNonBlank(address, "city", "town", "village", "municipality", "county");
        String province = firstNonBlank(address, "state", "province");
        String country = firstNonBlank(address, "country");
        String postalCode = firstNonBlank(address, "postcode");

        String name = stringVal(entry.get("name"));
        String displayName = stringVal(entry.get("display_name"));

        boolean hasStreetAddress = road != null;
        String streetAddress;
        if (road != null) {
            streetAddress = houseNumber != null ? houseNumber + " " + road : road;
        } else if (suburb != null) {
            streetAddress = suburb;
        } else if (name != null) {
            streetAddress = name;
        } else if (city != null) {
            streetAddress = city;
        } else if (province != null) {
            streetAddress = province;
        } else if (displayName != null) {
            streetAddress = displayName.split(",")[0].trim();
        } else {
            return null;
        }

        List<String> contextParts = new ArrayList<>();
        addDistinct(contextParts, suburb, streetAddress);
        addDistinct(contextParts, city, streetAddress);
        addDistinct(contextParts, province, streetAddress);
        addDistinct(contextParts, country, streetAddress);
        addDistinct(contextParts, postalCode, streetAddress);

        String areaContext = String.join(", ", contextParts);
        String formattedAddress = areaContext.isBlank()
                ? streetAddress
                : streetAddress + ", " + areaContext;

        String placeId = entry.get("place_id") != null
                ? String.valueOf(entry.get("place_id"))
                : UUID.randomUUID().toString();

        return LocationSuggestionDto.builder()
                .placeId(placeId)
                .streetAddress(streetAddress)
                .areaContext(areaContext)
                .formattedAddress(formattedAddress)
                .suburb(suburb)
                .city(city)
                .province(province)
                .country(country)
                .postalCode(postalCode)
                .hasStreetAddress(hasStreetAddress)
                .latitude(lat)
                .longitude(lon)
                .build();
    }

    private void cacheResult(String key, List<LocationSuggestionDto> results) {
        if (searchCache.size() >= MAX_CACHE_ENTRIES) {
            searchCache.entrySet().removeIf(e -> e.getValue().isExpired());
            if (searchCache.size() >= MAX_CACHE_ENTRIES) {
                searchCache.clear();
            }
        }
        searchCache.put(key, new CacheEntry(results, Instant.now().plus(CACHE_TTL)));
    }

    private void cacheReverseResult(String key, LocationSuggestionDto result) {
        if (reverseCache.size() >= MAX_CACHE_ENTRIES) {
            reverseCache.entrySet().removeIf(e -> e.getValue().isExpired());
            if (reverseCache.size() >= MAX_CACHE_ENTRIES) {
                reverseCache.clear();
            }
        }
        reverseCache.put(key, new ReverseCacheEntry(result, Instant.now().plus(CACHE_TTL)));
    }

    private static LocationSuggestionDto copyWithCoordinates(
            LocationSuggestionDto source,
            double latitude,
            double longitude
    ) {
        return LocationSuggestionDto.builder()
                .placeId(source.getPlaceId())
                .streetAddress(source.getStreetAddress())
                .areaContext(source.getAreaContext())
                .formattedAddress(source.getFormattedAddress())
                .suburb(source.getSuburb())
                .city(source.getCity())
                .province(source.getProvince())
                .country(source.getCountry())
                .postalCode(source.getPostalCode())
                .hasStreetAddress(source.isHasStreetAddress())
                .latitude(latitude)
                .longitude(longitude)
                .build();
    }

    private static void addDistinct(List<String> parts, String candidate, String primary) {
        if (candidate == null || candidate.isBlank()) return;
        String normalized = candidate.trim();
        if (normalized.equalsIgnoreCase(primary)) return;
        for (String existing : parts) {
            if (existing.equalsIgnoreCase(normalized)) return;
        }
        parts.add(normalized);
    }

    private static String firstNonBlank(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            String value = stringVal(map.get(key));
            if (value != null) return value;
        }
        return null;
    }

    private static String stringVal(Object value) {
        if (value == null) return null;
        String str = String.valueOf(value).trim();
        return str.isEmpty() ? null : str;
    }

    private static Double parseDouble(Object value) {
        if (value == null) return null;
        try {
            double parsed = Double.parseDouble(String.valueOf(value));
            return (Double.isNaN(parsed) || Double.isInfinite(parsed)) ? null : parsed;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private record CacheEntry(List<LocationSuggestionDto> results, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private record ReverseCacheEntry(LocationSuggestionDto result, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}
