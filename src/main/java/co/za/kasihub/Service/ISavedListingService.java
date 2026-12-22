package co.za.kasihub.Service;

import co.za.kasihub.DTO.ListingResponseDto;

import java.util.List;
import java.util.UUID;

public interface ISavedListingService {
    List<ListingResponseDto> getSavedListings(UUID userId);
    List<UUID> getSavedListingIds(UUID userId);
    ListingResponseDto saveListing(UUID userId, UUID listingId);
    void unsaveListing(UUID userId, UUID listingId);
}
