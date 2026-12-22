package co.za.kasihub.Service.implementation;

import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.SavedListing;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.SavedListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.ISavedListingService;
import co.za.kasihub.Service.WhatsAppUrlBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class SavedListingService implements ISavedListingService {

    private final SavedListingRepository savedListingRepository;
    private final ListingRepository listingRepository;
    private final UserRepository userRepository;
    private final WhatsAppUrlBuilder whatsAppUrlBuilder;

    public SavedListingService(
            SavedListingRepository savedListingRepository,
            ListingRepository listingRepository,
            UserRepository userRepository,
            WhatsAppUrlBuilder whatsAppUrlBuilder
    ) {
        this.savedListingRepository = savedListingRepository;
        this.listingRepository = listingRepository;
        this.userRepository = userRepository;
        this.whatsAppUrlBuilder = whatsAppUrlBuilder;
    }

    @Override
    public List<ListingResponseDto> getSavedListings(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user ID is required.");
        }
        return savedListingRepository.findActiveSavedByUserId(userId)
                .stream()
                .map(SavedListing::getListing)
                .map(this::toResponseDto)
                .toList();
    }

    @Override
    public List<UUID> getSavedListingIds(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user ID is required.");
        }
        return savedListingRepository.findActiveSavedListingIdsByUserId(userId);
    }

    @Override
    @Transactional
    public ListingResponseDto saveListing(UUID userId, UUID listingId) {
        if (userId == null || listingId == null) {
            throw new IllegalArgumentException("User ID and listing ID are required.");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User account not found."));
        Listing listing = listingRepository.findByIdWithProvider(listingId)
                .filter(Listing::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Active listing not found with id: " + listingId));

        if (!savedListingRepository.existsByUserUserIdAndListingId(userId, listingId)) {
            SavedListing bookmark = new SavedListing();
            bookmark.setUser(user);
            bookmark.setListing(listing);
            savedListingRepository.save(bookmark);
        }
        return toResponseDto(listing);
    }

    @Override
    @Transactional
    public void unsaveListing(UUID userId, UUID listingId) {
        if (userId == null || listingId == null) {
            throw new IllegalArgumentException("User ID and listing ID are required.");
        }
        savedListingRepository.deleteByUserUserIdAndListingId(userId, listingId);
    }

    private ListingResponseDto toResponseDto(Listing listing) {
        String deepLink = whatsAppUrlBuilder.buildDeepLink(listing.getWhatsappNumber(), listing.getTitle());
        return ListingResponseDto.fromEntity(listing, deepLink);
    }
}
