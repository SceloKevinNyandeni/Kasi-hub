package co.za.kasihub.Service;

import co.za.kasihub.DTO.CategoryResponseDto;
import co.za.kasihub.DTO.CreateListingRequest;
import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Domain.Category;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

public interface IListingService {

    List<ListingResponseDto> findNearby(double lat, double lng, double radiusMeters, Category category);

    default List<ListingResponseDto> findNearby(
            double lat,
            double lng,
            double radiusMeters,
            Category category,
            int page,
            int size
    ) {
        return findNearby(lat, lng, radiusMeters, category);
    }

    ListingResponseDto getById(UUID id);

    ListingResponseDto createNewListing(CreateListingRequest dto, UUID providerId);

    ListingResponseDto updateListing(UUID listingId, CreateListingRequest dto, UUID actorId);

    ListingResponseDto toggleListingStatus(UUID listingId, UUID actorId, Boolean active);

    List<ListingResponseDto> findByProviderId(UUID providerId);

    long countActiveByCategory(Category category);

    List<CategoryResponseDto> getAllCategorySummaries();

    UUID resolveAuthenticatedUserId(Authentication authentication);
}
