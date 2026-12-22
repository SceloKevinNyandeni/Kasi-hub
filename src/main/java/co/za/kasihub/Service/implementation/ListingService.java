package co.za.kasihub.Service.implementation;

import co.za.kasihub.Config.CacheConfig;
import co.za.kasihub.Config.SpatialConfig;
import co.za.kasihub.DTO.CategoryResponseDto;
import co.za.kasihub.DTO.CreateListingRequest;
import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Factory.ListingFactory;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.IListingService;
import co.za.kasihub.Service.WhatsAppUrlBuilder;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ListingService implements IListingService {

    public static final double DEFAULT_RADIUS_METERS = 5_000.0;
    public static final double MAX_RADIUS_METERS = 100_000.0;
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private final ListingRepository listingRepository;
    private final UserRepository userRepository;
    private final GeometryFactory geometryFactory;
    private final WhatsAppUrlBuilder whatsAppUrlBuilder;

    public ListingService(
            ListingRepository listingRepository,
            UserRepository userRepository,
            GeometryFactory geometryFactory,
            WhatsAppUrlBuilder whatsAppUrlBuilder
    ) {
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.geometryFactory = geometryFactory;
        this.whatsAppUrlBuilder = whatsAppUrlBuilder;
    }

    @Override
    public List<ListingResponseDto> findNearby(double lat, double lng, double radiusMeters, Category category) {
        validateSpatialQueryParameters(lat, lng, radiusMeters);

        List<Listing> listings = (category == null)
                ? listingRepository.findNearbyListings(lat, lng, radiusMeters)
                : listingRepository.findNearbyListingsByCategory(lat, lng, radiusMeters, category.name());

        return listings.stream()
                .map(listing -> toResponseDtoWithDistance(listing, lat, lng))
                .toList();
    }

    @Override
    public List<ListingResponseDto> findNearby(
            double lat,
            double lng,
            double radiusMeters,
            Category category,
            int page,
            int size
    ) {
        validateSpatialQueryParameters(lat, lng, radiusMeters);
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int offset = safePage * safeSize;

        List<Listing> listings = (category == null)
                ? listingRepository.findNearbyListingsPaged(lat, lng, radiusMeters, safeSize, offset)
                : listingRepository.findNearbyListingsByCategoryPaged(lat, lng, radiusMeters, category.name(), safeSize, offset);

        return listings.stream()
                .map(listing -> toResponseDtoWithDistance(listing, lat, lng))
                .toList();
    }

    @Override
    public ListingResponseDto getById(UUID id) {
        Listing listing = listingRepository.findByIdWithProvider(id)
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found with id: " + id));
        return toResponseDto(listing);
    }

    @Override
    @Transactional
    @CacheEvict(value = CacheConfig.CATEGORY_SUMMARIES_CACHE, allEntries = true)
    public ListingResponseDto createNewListing(CreateListingRequest dto, UUID providerId) {
        if (dto == null) {
            throw new IllegalArgumentException("Listing payload must not be null");
        }
        validateCoordinates(dto.getLatitude(), dto.getLongitude());

        User provider = userRepository.findById(providerId)
                .orElseThrow(() -> new ResourceNotFoundException("Provider user not found with id: " + providerId));

        if (!isAuthorizedProvider(provider)) {
            throw new AccessDeniedException("Only service providers or administrators can create listings");
        }

        // Validate and normalize WhatsApp number format before persisting
        String sanitizedWhatsapp = whatsAppUrlBuilder.sanitizePhoneNumber(dto.getWhatsappNumber());

        Listing listing = ListingFactory.createListing(
                provider,
                dto.getCategory(),
                dto.getTitle().trim(),
                dto.getDescription() != null ? dto.getDescription().trim() : null,
                dto.getPriceCents(),
                sanitizedWhatsapp,
                dto.getLatitude(),
                dto.getLongitude(),
                dto.getAddressText() != null ? dto.getAddressText().trim() : null,
                dto.getCapacity(),
                geometryFactory
        );

        Listing saved = listingRepository.save(listing);
        return toResponseDto(saved);
    }

    @Override
    @Transactional
    @CacheEvict(value = CacheConfig.CATEGORY_SUMMARIES_CACHE, allEntries = true)
    public ListingResponseDto updateListing(UUID listingId, CreateListingRequest dto, UUID actorId) {
        if (dto == null) {
            throw new IllegalArgumentException("Listing payload must not be null");
        }
        validateCoordinates(dto.getLatitude(), dto.getLongitude());

        Listing listing = listingRepository.findByIdWithProvider(listingId)
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found with id: " + listingId));

        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + actorId));

        boolean isOwnerProvider = isAuthorizedProvider(actor)
                && listing.getProvider() != null
                && actor.getUserId().equals(listing.getProvider().getUserId());
        boolean isAdmin = actor.getUserRole() == Role.ADMIN;

        if (!isOwnerProvider && !isAdmin) {
            throw new AccessDeniedException("You are not authorized to edit this listing");
        }

        String sanitizedWhatsapp = whatsAppUrlBuilder.sanitizePhoneNumber(dto.getWhatsappNumber());
        Point updatedLocation = geometryFactory.createPoint(
                new Coordinate(dto.getLongitude(), dto.getLatitude())
        );
        updatedLocation.setSRID(SpatialConfig.WGS84_SRID);

        listing.setCategory(dto.getCategory());
        listing.setTitle(dto.getTitle().trim());
        listing.setDescription(dto.getDescription() != null ? dto.getDescription().trim() : null);
        listing.setPriceCents(dto.getPriceCents());
        listing.setWhatsappNumber(sanitizedWhatsapp);
        listing.setLocation(updatedLocation);
        listing.setAddressText(dto.getAddressText() != null ? dto.getAddressText().trim() : null);
        listing.setCapacity(dto.getCapacity());

        Listing saved = listingRepository.save(listing);
        return toResponseDto(saved);
    }

    @Override
    @Transactional
    @CacheEvict(value = CacheConfig.CATEGORY_SUMMARIES_CACHE, allEntries = true)
    public ListingResponseDto toggleListingStatus(UUID listingId, UUID actorId, Boolean active) {
        Listing listing = listingRepository.findByIdWithProvider(listingId)
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found with id: " + listingId));

        User actor = userRepository.findById(actorId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + actorId));

        boolean isOwnerProvider = isAuthorizedProvider(actor)
                && listing.getProvider() != null
                && actor.getUserId().equals(listing.getProvider().getUserId());
        boolean isAdmin = actor.getUserRole() == Role.ADMIN;

        if (!isOwnerProvider && !isAdmin) {
            throw new AccessDeniedException("You are not authorized to change the status of this listing");
        }

        boolean newStatus = (active != null) ? active : !listing.isActive();
        listing.setActive(newStatus);

        Listing saved = listingRepository.save(listing);
        return toResponseDto(saved);
    }

    @Override
    public List<ListingResponseDto> findByProviderId(UUID providerId) {
        return listingRepository.findByProviderId(providerId)
                .stream()
                .map(this::toResponseDto)
                .toList();
    }

    @Override
    public long countActiveByCategory(Category category) {
        if (category == null) {
            throw new IllegalArgumentException("Category must not be null");
        }
        return listingRepository.countActiveByCategory(category);
    }

    @Override
    @Cacheable(CacheConfig.CATEGORY_SUMMARIES_CACHE)
    public List<CategoryResponseDto> getAllCategorySummaries() {
        Map<Category, Long> counts = new EnumMap<>(Category.class);
        List<Object[]> grouped = listingRepository.countActiveGroupedByCategory();
        if (grouped != null) {
            for (Object[] row : grouped) {
                if (row != null && row.length >= 2 && row[0] instanceof Category cat && row[1] instanceof Number num) {
                    counts.put(cat, num.longValue());
                }
            }
        }
        return Arrays.stream(Category.values())
                .map(category -> CategoryResponseDto.builder()
                        .category(category)
                        .displayName(category.getDisplayName())
                        .activeListingCount(counts.getOrDefault(category, 0L))
                        .build())
                .toList();
    }

    @Override
    public UUID resolveAuthenticatedUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication is required");
        }

        String principalName = authentication.getName();
        if (principalName == null || principalName.isBlank()) {
            throw new AccessDeniedException("Unable to determine authenticated user identity");
        }

        return parseUuidOrLookupUser(principalName);
    }

    private UUID parseUuidOrLookupUser(String identifier) {
        try {
            UUID uuid = UUID.fromString(identifier);
            if (userRepository.existsById(uuid)) {
                return uuid;
            }
        } catch (IllegalArgumentException ignored) {
            // Identifier is not a UUID; fall through to email / phone lookup
        }

        Optional<User> byEmail = userRepository.findByEmail(identifier);
        if (byEmail.isPresent()) {
            return byEmail.get().getUserId();
        }

        Optional<User> byPhone = userRepository.findByPhoneNumber(identifier);
        if (byPhone.isPresent()) {
            return byPhone.get().getUserId();
        }

        throw new ResourceNotFoundException("Authenticated user account not found for principal: " + identifier);
    }

    private boolean isAuthorizedProvider(User user) {
        return user.getUserRole() == Role.SERVICE_PROVIDER || user.getUserRole() == Role.ADMIN;
    }

    private void validateSpatialQueryParameters(double lat, double lng, double radiusMeters) {
        validateCoordinates(lat, lng);
        if (Double.isNaN(radiusMeters) || Double.isInfinite(radiusMeters) || radiusMeters <= 0) {
            throw new IllegalArgumentException("radiusMeters must be greater than 0");
        }
        if (radiusMeters > MAX_RADIUS_METERS) {
            throw new IllegalArgumentException("radiusMeters must not exceed " + (int) MAX_RADIUS_METERS + " meters");
        }
    }

    private void validateCoordinates(Double lat, Double lng) {
        if (lat == null || Double.isNaN(lat) || Double.isInfinite(lat) || lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("Latitude must be between -90.0 and 90.0");
        }
        if (lng == null || Double.isNaN(lng) || Double.isInfinite(lng) || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("Longitude must be between -180.0 and 180.0");
        }
    }

    private ListingResponseDto toResponseDto(Listing listing) {
        String deepLink = whatsAppUrlBuilder.buildDeepLink(listing.getWhatsappNumber(), listing.getTitle());
        return ListingResponseDto.fromEntity(listing, deepLink);
    }

    private ListingResponseDto toResponseDtoWithDistance(Listing listing, double originLat, double originLng) {
        String deepLink = whatsAppUrlBuilder.buildDeepLink(listing.getWhatsappNumber(), listing.getTitle());
        Double distanceMeters = null;
        if (listing.getLocation() != null) {
            distanceMeters = haversineDistanceMeters(
                    originLat,
                    originLng,
                    listing.getLocation().getY(),
                    listing.getLocation().getX()
            );
        }
        return ListingResponseDto.fromEntity(listing, deepLink, distanceMeters);
    }

    private static double haversineDistanceMeters(double lat1, double lng1, double lat2, double lng2) {
        final double earthRadiusMeters = 6_371_008.8;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return Math.round(earthRadiusMeters * c * 10.0) / 10.0;
    }
}
