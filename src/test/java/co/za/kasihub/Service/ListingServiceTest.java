package co.za.kasihub.Service;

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
import co.za.kasihub.Service.implementation.ListingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.GeometryFactory;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ListingServiceTest {

    @Mock
    private ListingRepository listingRepository;

    @Mock
    private UserRepository userRepository;

    private GeometryFactory geometryFactory;
    private WhatsAppUrlBuilder whatsAppUrlBuilder;
    private ListingService listingService;

    private User provider;
    private User seeker;
    private User admin;

    @BeforeEach
    void setUp() {
        geometryFactory = new SpatialConfig().geometryFactory();
        whatsAppUrlBuilder = new WhatsAppUrlBuilder();
        listingService = new ListingService(listingRepository, userRepository, geometryFactory, whatsAppUrlBuilder);

        provider = buildUser(UUID.randomUUID(), "Thabo Mokoena", "thabo@kasihub.co.za", "0821112222", Role.SERVICE_PROVIDER);
        seeker = buildUser(UUID.randomUUID(), "Nomsa Dlamini", "nomsa@kasihub.co.za", "0833334444", Role.USER);
        admin = buildUser(UUID.randomUUID(), "Kasi Admin", "admin@kasihub.co.za", "0845556666", Role.ADMIN);
    }

    @Test
    void findNearby_withoutCategory_queriesAllActiveNearbyAndMapsCoordinatesAndDeepLink() {
        Listing listing = ListingFactory.createListing(
                provider, Category.SCHOOL_TRANSPORT, "Orlando East Scholar Transport",
                "Safe daily pickup", 65000L, "27821112222",
                -26.2361, 27.9345, "Orlando East, Soweto", 14, geometryFactory
        );
        listing.setId(UUID.randomUUID());

        when(listingRepository.findNearbyListings(-26.24, 27.93, 3000.0)).thenReturn(List.of(listing));

        List<ListingResponseDto> results = listingService.findNearby(-26.24, 27.93, 3000.0, null);

        assertThat(results).hasSize(1);
        ListingResponseDto dto = results.getFirst();
        assertThat(dto.getId()).isEqualTo(listing.getId());
        assertThat(dto.getProviderId()).isEqualTo(provider.getUserId());
        assertThat(dto.getCategory()).isEqualTo(Category.SCHOOL_TRANSPORT);
        assertThat(dto.getLatitude()).isEqualTo(-26.2361);
        assertThat(dto.getLongitude()).isEqualTo(27.9345);
        assertThat(dto.getDistanceMeters()).isNotNull().isGreaterThan(0.0).isLessThan(1000.0);
        assertThat(dto.getPriceCents()).isEqualTo(65000L);
        assertThat(dto.getWhatsappUrl()).startsWith("https://wa.me/27821112222?text=");
        verify(listingRepository).findNearbyListings(-26.24, 27.93, 3000.0);
        verify(listingRepository, never()).findNearbyListingsByCategory(anyDouble(), anyDouble(), anyDouble(), anyString());
    }

    @Test
    void findNearby_withCategory_queriesFilteredRepositoryMethod() {
        when(listingRepository.findNearbyListingsByCategory(-26.24, 27.93, 5000.0, "BACKROOM"))
                .thenReturn(List.of());

        List<ListingResponseDto> results = listingService.findNearby(-26.24, 27.93, 5000.0, Category.BACKROOM);

        assertThat(results).isEmpty();
        verify(listingRepository).findNearbyListingsByCategory(-26.24, 27.93, 5000.0, "BACKROOM");
    }

    @Test
    void findNearby_rejectsInvalidCoordinatesAndRadius() {
        assertThatThrownBy(() -> listingService.findNearby(91.0, 27.9, 1000.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Latitude");
        assertThatThrownBy(() -> listingService.findNearby(-26.2, -181.0, 1000.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Longitude");
        assertThatThrownBy(() -> listingService.findNearby(-26.2, 27.9, 0.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("radiusMeters");
        assertThatThrownBy(() -> listingService.findNearby(-26.2, 27.9, 200_000.0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("radiusMeters");
    }

    @Test
    void getById_returnsListingWhenFound() {
        UUID id = UUID.randomUUID();
        Listing listing = ListingFactory.createListing(
                provider, Category.BACKROOM, "Tiled Backroom with WiFi",
                "Water included", 250000L, "27821112222",
                -26.25, 27.90, "Diepkloof Zone 3", 1, geometryFactory
        );
        listing.setId(id);

        when(listingRepository.findByIdWithProvider(id)).thenReturn(Optional.of(listing));

        ListingResponseDto dto = listingService.getById(id);

        assertThat(dto.getId()).isEqualTo(id);
        assertThat(dto.getProviderName()).isEqualTo("Thabo Mokoena");
        assertThat(dto.getWhatsappUrl()).startsWith("https://wa.me/27821112222?text=");
    }

    @Test
    void getById_throwsNotFoundWhenMissing() {
        UUID id = UUID.randomUUID();
        when(listingRepository.findByIdWithProvider(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> listingService.getById(id))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createNewListing_persistsSpatialPointSrid4326ForServiceProvider() {
        CreateListingRequest request = validCreateRequest();

        when(userRepository.findById(provider.getUserId())).thenReturn(Optional.of(provider));
        when(listingRepository.save(any(Listing.class))).thenAnswer(invocation -> {
            Listing saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        ListingResponseDto response = listingService.createNewListing(request, provider.getUserId());

        ArgumentCaptor<Listing> captor = ArgumentCaptor.forClass(Listing.class);
        verify(listingRepository).save(captor.capture());

        Listing savedEntity = captor.getValue();
        assertThat(savedEntity.getLocation().getSRID()).isEqualTo(4326);
        assertThat(savedEntity.getLocation().getX()).isEqualTo(27.9345);
        assertThat(savedEntity.getLocation().getY()).isEqualTo(-26.2361);
        assertThat(savedEntity.getWhatsappNumber()).isEqualTo("27821112222");
        assertThat(savedEntity.isActive()).isTrue();
        assertThat(savedEntity.getCapacity()).isEqualTo(12);

        assertThat(response.getId()).isNotNull();
        assertThat(response.getLatitude()).isEqualTo(-26.2361);
        assertThat(response.getLongitude()).isEqualTo(27.9345);
        assertThat(response.getWhatsappUrl()).startsWith("https://wa.me/27821112222?text=");
    }

    @Test
    void createNewListing_rejectsSeekerRole() {
        when(userRepository.findById(seeker.getUserId())).thenReturn(Optional.of(seeker));

        assertThatThrownBy(() -> listingService.createNewListing(validCreateRequest(), seeker.getUserId()))
                .isInstanceOf(AccessDeniedException.class);
        verify(listingRepository, never()).save(any());
    }

    @Test
    void toggleListingStatus_flipsActiveStateForOwningProvider() {
        UUID listingId = UUID.randomUUID();
        Listing listing = ListingFactory.createListing(
                provider, Category.BACKROOM, "Neat Backroom", null,
                220000L, "27821112222", -26.25, 27.90, "Pimville", 1, geometryFactory
        );
        listing.setId(listingId);
        listing.setActive(true);

        when(listingRepository.findByIdWithProvider(listingId)).thenReturn(Optional.of(listing));
        when(userRepository.findById(provider.getUserId())).thenReturn(Optional.of(provider));
        when(listingRepository.save(any(Listing.class))).thenAnswer(inv -> inv.getArgument(0));

        ListingResponseDto toggled = listingService.toggleListingStatus(listingId, provider.getUserId(), null);
        assertThat(toggled.isActive()).isFalse();

        ListingResponseDto reactivated = listingService.toggleListingStatus(listingId, provider.getUserId(), true);
        assertThat(reactivated.isActive()).isTrue();
    }

    @Test
    void toggleListingStatus_rejectsDifferentProviderButAllowsAdmin() {
        UUID listingId = UUID.randomUUID();
        User otherProvider = buildUser(UUID.randomUUID(), "Other Provider", "other@kasihub.co.za", "0829998888", Role.SERVICE_PROVIDER);
        Listing listing = ListingFactory.createListing(
                provider, Category.DAYCARE, "Little Stars Creche", null,
                120000L, "27821112222", -26.25, 27.90, "Meadowlands", 20, geometryFactory
        );
        listing.setId(listingId);

        when(listingRepository.findByIdWithProvider(listingId)).thenReturn(Optional.of(listing));
        when(userRepository.findById(otherProvider.getUserId())).thenReturn(Optional.of(otherProvider));

        assertThatThrownBy(() -> listingService.toggleListingStatus(listingId, otherProvider.getUserId(), false))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findById(admin.getUserId())).thenReturn(Optional.of(admin));
        when(listingRepository.save(any(Listing.class))).thenAnswer(inv -> inv.getArgument(0));

        ListingResponseDto adminUpdated = listingService.toggleListingStatus(listingId, admin.getUserId(), false);
        assertThat(adminUpdated.isActive()).isFalse();
    }

    @Test
    void updateListing_allowsOwningProviderAndRejectsOtherProvider() {
        UUID listingId = UUID.randomUUID();
        Listing existing = ListingFactory.createListing(
                provider, Category.BACKROOM, "Original Room", "Old desc",
                200000L, "27821112222", -26.25, 27.90, "Pimville", 1, geometryFactory
        );
        existing.setId(listingId);

        CreateListingRequest editReq = validCreateRequest();
        editReq.setTitle("Updated Sandton Shuttle");
        editReq.setPriceCents(110000L);
        editReq.setCapacity(15);

        User otherProvider = buildUser(UUID.randomUUID(), "Other Provider", "other@kasihub.co.za", "0829998888", Role.SERVICE_PROVIDER);

        when(listingRepository.findByIdWithProvider(listingId)).thenReturn(Optional.of(existing));
        when(userRepository.findById(otherProvider.getUserId())).thenReturn(Optional.of(otherProvider));

        assertThatThrownBy(() -> listingService.updateListing(listingId, editReq, otherProvider.getUserId()))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findById(provider.getUserId())).thenReturn(Optional.of(provider));
        when(listingRepository.save(any(Listing.class))).thenAnswer(inv -> inv.getArgument(0));

        ListingResponseDto updated = listingService.updateListing(listingId, editReq, provider.getUserId());
        assertThat(updated.getTitle()).isEqualTo("Updated Sandton Shuttle");
        assertThat(updated.getPriceCents()).isEqualTo(110000L);
        assertThat(updated.getCapacity()).isEqualTo(15);
        assertThat(updated.getCategory()).isEqualTo(Category.WORK_TRANSPORT);
        assertThat(updated.isActive()).isTrue();
    }

    @Test
    void getAllCategorySummaries_returnsCountsForEveryCategory() {
        List<Object[]> grouped = List.<Object[]>of(
                new Object[]{Category.SCHOOL_TRANSPORT, 5L}
        );
        when(listingRepository.countActiveGroupedByCategory()).thenReturn(grouped);

        List<CategoryResponseDto> summaries = listingService.getAllCategorySummaries();

        assertThat(summaries).hasSize(Category.values().length);
        assertThat(summaries)
                .filteredOn(s -> s.getCategory() == Category.SCHOOL_TRANSPORT)
                .singleElement()
                .extracting(CategoryResponseDto::getActiveListingCount)
                .isEqualTo(5L);
    }

    @Test
    void resolveAuthenticatedUserId_supportsEmailAndUuidPrincipal() {
        when(userRepository.findByEmail("thabo@kasihub.co.za")).thenReturn(Optional.of(provider));
        Authentication emailAuth = UsernamePasswordAuthenticationToken.authenticated(
                "thabo@kasihub.co.za", "N/A", List.of()
        );
        assertThat(listingService.resolveAuthenticatedUserId(emailAuth)).isEqualTo(provider.getUserId());

        when(userRepository.existsById(provider.getUserId())).thenReturn(true);
        Authentication uuidAuth = UsernamePasswordAuthenticationToken.authenticated(
                provider.getUserId().toString(), "N/A", List.of()
        );
        assertThat(listingService.resolveAuthenticatedUserId(uuidAuth)).isEqualTo(provider.getUserId());
    }

    private CreateListingRequest validCreateRequest() {
        CreateListingRequest req = new CreateListingRequest();
        req.setCategory(Category.WORK_TRANSPORT);
        req.setTitle("Sandton Morning Staff Shuttle");
        req.setDescription("Reliable daily shuttle departing 06:00");
        req.setPriceCents(95000L);
        req.setWhatsappNumber("082 111 2222");
        req.setLatitude(-26.2361);
        req.setLongitude(27.9345);
        req.setAddressText("Orlando East, Soweto");
        req.setCapacity(12);
        return req;
    }

    private User buildUser(UUID id, String fullName, String email, String phone, Role role) {
        User u = new User();
        u.setUserId(id);
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPhoneNumber(phone);
        u.setUserRole(role);
        u.setCreatedAt(Instant.now());
        return u;
    }
}
