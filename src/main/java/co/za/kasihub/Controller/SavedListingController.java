package co.za.kasihub.Controller;

import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Service.IListingService;
import co.za.kasihub.Service.ISavedListingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/saved-listings")
public class SavedListingController {

    private final ISavedListingService savedListingService;
    private final IListingService listingService;

    public SavedListingController(
            ISavedListingService savedListingService,
            IListingService listingService
    ) {
        this.savedListingService = savedListingService;
        this.listingService = listingService;
    }

    @GetMapping
    public ResponseEntity<List<ListingResponseDto>> getSavedListings(Authentication auth) {
        UUID userId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(savedListingService.getSavedListings(userId));
    }

    @GetMapping("/ids")
    public ResponseEntity<List<UUID>> getSavedListingIds(Authentication auth) {
        UUID userId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(savedListingService.getSavedListingIds(userId));
    }

    @PostMapping("/{listingId}")
    public ResponseEntity<ListingResponseDto> saveListing(
            @PathVariable UUID listingId,
            Authentication auth
    ) {
        UUID userId = listingService.resolveAuthenticatedUserId(auth);
        ListingResponseDto saved = savedListingService.saveListing(userId, listingId);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @DeleteMapping("/{listingId}")
    public ResponseEntity<Void> unsaveListing(
            @PathVariable UUID listingId,
            Authentication auth
    ) {
        UUID userId = listingService.resolveAuthenticatedUserId(auth);
        savedListingService.unsaveListing(userId, listingId);
        return ResponseEntity.noContent().build();
    }
}
