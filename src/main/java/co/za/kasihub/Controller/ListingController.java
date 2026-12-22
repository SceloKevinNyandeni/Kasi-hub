package co.za.kasihub.Controller;

import co.za.kasihub.DTO.CreateListingRequest;
import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.DTO.UpdateListingStatusRequest;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Service.IListingService;
import co.za.kasihub.Service.implementation.ListingService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/listings")
public class ListingController {

    private final IListingService listingService;

    public ListingController(IListingService listingService) {
        this.listingService = listingService;
    }

    @GetMapping("/nearby")
    public ResponseEntity<List<ListingResponseDto>> getNearby(
            @RequestParam double lat,
            @RequestParam double lng,
            @RequestParam(name = "radiusMeters", required = false) Double radiusMeters,
            @RequestParam(name = "radius", required = false) Double radius,
            @RequestParam(name = "category", required = false) Category category,
            @RequestParam(name = "cat", required = false) Category cat,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size
    ) {
        double effectiveRadius = radiusMeters != null
                ? radiusMeters
                : (radius != null ? radius : ListingService.DEFAULT_RADIUS_METERS);
        Category effectiveCategory = category != null ? category : cat;

        if (page != null || size != null) {
            int safePage = page != null ? Math.max(0, page) : 0;
            int safeSize = size != null
                    ? Math.max(1, Math.min(size, ListingService.MAX_PAGE_SIZE))
                    : ListingService.DEFAULT_PAGE_SIZE;
            List<ListingResponseDto> results = listingService.findNearby(
                    lat, lng, effectiveRadius, effectiveCategory, safePage, safeSize
            );
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(Duration.ofSeconds(15)).cachePublic())
                    .header("X-Page", String.valueOf(safePage))
                    .header("X-Page-Size", String.valueOf(safeSize))
                    .header("X-Has-More", String.valueOf(results.size() == safeSize))
                    .body(results);
        }

        List<ListingResponseDto> results = listingService.findNearby(lat, lng, effectiveRadius, effectiveCategory);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(15)).cachePublic())
                .body(results);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ListingResponseDto> getById(@PathVariable UUID id, Authentication auth) {
        ListingResponseDto dto = listingService.getById(id);
        if (!dto.isActive() && !isOwner(auth, dto.getProviderId())) {
            throw new ResourceNotFoundException("Listing not found with id: " + id);
        }
        return ResponseEntity.ok(dto);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SERVICE_PROVIDER', 'ADMIN')")
    public ResponseEntity<ListingResponseDto> createListing(
            @Valid @RequestBody CreateListingRequest req,
            Authentication auth
    ) {
        UUID providerId = listingService.resolveAuthenticatedUserId(auth);
        ListingResponseDto created = listingService.createNewListing(req, providerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SERVICE_PROVIDER', 'ADMIN')")
    public ResponseEntity<ListingResponseDto> updateListing(
            @PathVariable UUID id,
            @Valid @RequestBody CreateListingRequest req,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        ListingResponseDto updated = listingService.updateListing(id, req, actorId);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('SERVICE_PROVIDER', 'ADMIN')")
    public ResponseEntity<ListingResponseDto> toggleStatus(
            @PathVariable UUID id,
            @RequestBody(required = false) UpdateListingStatusRequest req,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        Boolean targetState = req != null ? req.getActive() : null;
        ListingResponseDto updated = listingService.toggleListingStatus(id, actorId, targetState);
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/my")
    public ResponseEntity<List<ListingResponseDto>> getMyListings(Authentication auth) {
        UUID providerId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(listingService.findByProviderId(providerId));
    }

    @GetMapping("/provider/{providerId}")
    public ResponseEntity<List<ListingResponseDto>> getByProvider(
            @PathVariable UUID providerId,
            Authentication auth
    ) {
        List<ListingResponseDto> listings = listingService.findByProviderId(providerId);
        if (isOwner(auth, providerId)) {
            return ResponseEntity.ok(listings);
        }
        return ResponseEntity.ok(listings.stream().filter(ListingResponseDto::isActive).toList());
    }

    private boolean isOwner(Authentication auth, UUID providerId) {
        if (auth == null || !auth.isAuthenticated() || providerId == null) {
            return false;
        }
        try {
            UUID actorId = listingService.resolveAuthenticatedUserId(auth);
            return providerId.equals(actorId);
        } catch (RuntimeException ex) {
            return false;
        }
    }
}
