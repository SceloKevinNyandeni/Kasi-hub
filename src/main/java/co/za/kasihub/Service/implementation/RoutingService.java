package co.za.kasihub.Service.implementation;

import co.za.kasihub.DTO.DrivingRouteDto;
import co.za.kasihub.Exception.RoutingUnavailableException;
import co.za.kasihub.Service.IRoutingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Backend driving-route proxy.
 * Default provider: OpenRouteService (server-side API key; Leaflet + OSM compliant).
 * Never stores or logs user coordinates and explicitly rejects public demo servers.
 */
@Service
public class RoutingService implements IRoutingService {

    public static final String PROVIDER_OPENROUTESERVICE = "openrouteservice";
    public static final String ORS_ATTRIBUTION =
            "© openrouteservice.org by HeiGIT | Map data © OpenStreetMap contributors";

    private static final String FORBIDDEN_PUBLIC_DEMO_HOST = "router.project-osrm.org";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String provider;
    private final String baseUrl;
    private final String apiKey;

    @Autowired
    public RoutingService(
            @Value("${kasihub.routing.provider:openrouteservice}") String provider,
            @Value("${kasihub.routing.base-url:https://api.openrouteservice.org}") String baseUrl,
            @Value("${kasihub.routing.api-key:}") String apiKey,
            @Value("${kasihub.routing.timeout-ms:5000}") int timeoutMs,
            @Value("${kasihub.geocoding.user-agent:KasiHub/1.0 (co.za.kasihub)}") String userAgent
    ) {
        this(buildRestClient(timeoutMs, userAgent), provider, baseUrl, apiKey);
    }

    public RoutingService(RestClient restClient, String provider, String baseUrl, String apiKey) {
        this.restClient = restClient;
        this.provider = (provider == null || provider.isBlank())
                ? PROVIDER_OPENROUTESERVICE
                : provider.trim().toLowerCase(Locale.ROOT);
        String cleanedUrl = (baseUrl == null || baseUrl.isBlank())
                ? "https://api.openrouteservice.org"
                : baseUrl.trim();
        this.baseUrl = cleanedUrl.endsWith("/")
                ? cleanedUrl.substring(0, cleanedUrl.length() - 1)
                : cleanedUrl;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    private static RestClient buildRestClient(int timeoutMs, String userAgent) {
        int safeTimeout = Math.max(1000, Math.min(timeoutMs, 15000));
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(safeTimeout));
        requestFactory.setReadTimeout(Duration.ofMillis(safeTimeout));

        return RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .defaultHeader(HttpHeaders.ACCEPT, "application/geo+json, application/json")
                .build();
    }

    @Override
    public DrivingRouteDto calculateDrivingRoute(
            double originLat,
            double originLng,
            double destLat,
            double destLng
    ) {
        validateCoordinates("Origin", originLat, originLng);
        validateCoordinates("Destination", destLat, destLng);

        if (baseUrl.toLowerCase(Locale.ROOT).contains(FORBIDDEN_PUBLIC_DEMO_HOST)) {
            throw new RoutingUnavailableException(
                    "UNCONFIGURED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Public demo routing servers are not permitted."
            );
        }

        if (!PROVIDER_OPENROUTESERVICE.equals(provider)) {
            throw new RoutingUnavailableException(
                    "UNCONFIGURED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Configured routing provider is not supported."
            );
        }

        if (apiKey.isEmpty()) {
            throw new RoutingUnavailableException(
                    "UNCONFIGURED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Driving route service is not configured."
            );
        }

        return requestOpenRouteService(originLat, originLng, destLat, destLng);
    }

    private DrivingRouteDto requestOpenRouteService(
            double originLat,
            double originLng,
            double destLat,
            double destLng
    ) {
        String endpoint = baseUrl + "/v2/directions/driving-car/geojson";
        Map<String, Object> body = Map.of(
                "coordinates", List.of(
                        List.of(originLng, originLat),
                        List.of(destLng, destLat)
                )
        );

        Map<String, Object> response;
        try {
            response = restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (HttpClientErrorException.TooManyRequests ex) {
            throw new RoutingUnavailableException(
                    "RATE_LIMITED",
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Driving route service rate limit reached.",
                    ex
            );
        } catch (HttpClientErrorException.NotFound ex) {
            throw new RoutingUnavailableException(
                    "NO_ROUTE",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "No drivable route was found between these points.",
                    ex
            );
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            if (code == 429) {
                throw new RoutingUnavailableException(
                        "RATE_LIMITED",
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Driving route service rate limit reached.",
                        ex
                );
            }
            if (code == 400 || code == 404 || code == 422) {
                throw new RoutingUnavailableException(
                        "NO_ROUTE",
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "No drivable route was found between these points.",
                        ex
                );
            }
            throw new RoutingUnavailableException(
                    "UPSTREAM_ERROR",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Driving route service is temporarily unavailable.",
                    ex
            );
        } catch (ResourceAccessException ex) {
            boolean isTimeout = isTimeoutException(ex);
            throw new RoutingUnavailableException(
                    isTimeout ? "TIMEOUT" : "UPSTREAM_ERROR",
                    isTimeout ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.SERVICE_UNAVAILABLE,
                    isTimeout
                            ? "Driving route request timed out."
                            : "Driving route service is temporarily unavailable.",
                    ex
            );
        } catch (RestClientException ex) {
            throw new RoutingUnavailableException(
                    "UPSTREAM_ERROR",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Driving route service is temporarily unavailable.",
                    ex
            );
        }

        return parseOpenRouteServiceGeoJson(response);
    }

    @SuppressWarnings("unchecked")
    DrivingRouteDto parseOpenRouteServiceGeoJson(Map<String, Object> response) {
        if (response == null) {
            throw new RoutingUnavailableException(
                    "NO_ROUTE",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "No drivable route was found between these points."
            );
        }

        Object featuresObj = response.get("features");
        if (!(featuresObj instanceof List<?> features) || features.isEmpty()
                || !(features.get(0) instanceof Map<?, ?> feature)) {
            throw new RoutingUnavailableException(
                    "NO_ROUTE",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "No drivable route was found between these points."
            );
        }

        Map<String, Object> properties = feature.get("properties") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        Map<String, Object> summary = properties.get("summary") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();

        Double distanceMeters = toFiniteDouble(summary.get("distance"));
        Double durationSeconds = toFiniteDouble(summary.get("duration"));

        Map<String, Object> geometry = feature.get("geometry") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        Object rawCoordsObj = geometry.get("coordinates");
        if (!(rawCoordsObj instanceof List<?> rawCoords) || rawCoords.size() < 2) {
            throw new RoutingUnavailableException(
                    "NO_ROUTE",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "No drivable route geometry was returned."
            );
        }

        List<List<Double>> latLngPath = new ArrayList<>(rawCoords.size());
        for (Object pointObj : rawCoords) {
            if (!(pointObj instanceof List<?> pair) || pair.size() < 2) continue;
            Double lng = toFiniteDouble(pair.get(0));
            Double lat = toFiniteDouble(pair.get(1));
            if (lat == null || lng == null || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                continue;
            }
            latLngPath.add(List.of(lat, lng));
        }

        if (latLngPath.size() < 2 || distanceMeters == null || distanceMeters < 0
                || durationSeconds == null || durationSeconds < 0) {
            throw new RoutingUnavailableException(
                    "NO_ROUTE",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "No drivable route was found between these points."
            );
        }

        return DrivingRouteDto.builder()
                .provider(PROVIDER_OPENROUTESERVICE)
                .attribution(ORS_ATTRIBUTION)
                .distanceMeters(Math.round(distanceMeters * 10.0) / 10.0)
                .durationSeconds(Math.round(durationSeconds * 10.0) / 10.0)
                .coordinates(latLngPath)
                .build();
    }

    private static void validateCoordinates(String label, double lat, double lng) {
        if (Double.isNaN(lat) || Double.isInfinite(lat) || lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException(label + " latitude must be between -90.0 and 90.0");
        }
        if (Double.isNaN(lng) || Double.isInfinite(lng) || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException(label + " longitude must be between -180.0 and 180.0");
        }
        if (lat == 0.0 && lng == 0.0) {
            throw new IllegalArgumentException(label + " coordinates are invalid");
        }
    }

    private static Double toFiniteDouble(Object value) {
        if (value == null) return null;
        if (value instanceof Number num) {
            double d = num.doubleValue();
            return (Double.isNaN(d) || Double.isInfinite(d)) ? null : d;
        }
        try {
            double d = Double.parseDouble(String.valueOf(value));
            return (Double.isNaN(d) || Double.isInfinite(d)) ? null : d;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean isTimeoutException(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof SocketTimeoutException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
