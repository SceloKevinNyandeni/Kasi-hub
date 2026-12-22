package co.za.kasihub.Service;

import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.SavedListing;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.SavedListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.implementation.SavedListingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SavedListingServiceTest {

    @Mock
    private SavedListingRepository savedListingRepository;

    @Mock
    private ListingRepository listingRepository;

    @Mock
    private UserRepository userRepository;

    private SavedListingService savedListingService;
    private GeometryFactory geometryFactory;

    @BeforeEach
    void setUp() {
        savedListingService = new SavedListingService(
                savedListingRepository,
                listingRepository,
                userRepository,
                new WhatsAppUrlBuilder()
        );
        geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);
    }

    private Listing makeListing(UUID id, boolean active) {
        User provider = new User();
        provider.setUserId(UUID.randomUUID());
        provider.setFullName("Naledi Transport");
        provider.setUserRole(Role.SERVICE_PROVIDER);

        Listing listing = new Listing();
        listing.setId(id);
        listing.setProvider(provider);
        listing.setCategory(Category.SCHOOL_TRANSPORT);
        listing.setTitle("Soweto Morning Lift");
        listing.setWhatsappNumber("27821234567");
        listing.setLocation(geometryFactory.createPoint(new Coordinate(27.9087, -26.2389)));
        listing.setActive(active);
        listing.setCreatedAt(Instant.now());
        return listing;
    }

    @Test
    void saveListing_savesIdempotentlyAndRejectsInactiveListings() {
        UUID userId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        User user = new User();
        user.setUserId(userId);
        Listing activeListing = makeListing(listingId, true);

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(listingRepository.findByIdWithProvider(listingId)).thenReturn(Optional.of(activeListing));
        when(savedListingRepository.existsByUserUserIdAndListingId(userId, listingId))
                .thenReturn(false)
                .thenReturn(true);

        ListingResponseDto first = savedListingService.saveListing(userId, listingId);
        assertThat(first.getId()).isEqualTo(listingId);
        assertThat(first.getTitle()).isEqualTo("Soweto Morning Lift");
        verify(savedListingRepository).save(any(SavedListing.class));

        // Second save is idempotent and does not insert duplicate row
        savedListingService.saveListing(userId, listingId);
        verify(savedListingRepository).save(any(SavedListing.class));

        // Inactive listing cannot be bookmarked
        UUID pausedId = UUID.randomUUID();
        when(listingRepository.findByIdWithProvider(pausedId)).thenReturn(Optional.of(makeListing(pausedId, false)));
        assertThatThrownBy(() -> savedListingService.saveListing(userId, pausedId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getSavedListingsAndUnsave_delegateCleanly() {
        UUID userId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        SavedListing bookmark = new SavedListing();
        bookmark.setListing(makeListing(listingId, true));

        when(savedListingRepository.findActiveSavedByUserId(userId)).thenReturn(List.of(bookmark));
        when(savedListingRepository.findActiveSavedListingIdsByUserId(userId)).thenReturn(List.of(listingId));

        List<ListingResponseDto> results = savedListingService.getSavedListings(userId);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getWhatsappUrl()).contains("wa.me/27821234567");
        assertThat(savedListingService.getSavedListingIds(userId)).containsExactly(listingId);

        savedListingService.unsaveListing(userId, listingId);
        verify(savedListingRepository).deleteByUserUserIdAndListingId(userId, listingId);
    }
}
