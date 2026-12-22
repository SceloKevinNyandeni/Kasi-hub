package co.za.kasihub.Repository;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Factory.ListingFactory;
import co.za.kasihub.Factory.UserFactory;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.GeometryFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class ListingRepositoryIntegrationTest {

    @Autowired
    private ListingRepository listingRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GeometryFactory geometryFactory;

    @Test
    void persistsListingWithSpatialPointAndProviderRelationship() {
        User provider = userRepository.save(UserFactory.createUser(
                "Sipho Khumalo",
                "0821234567",
                "sipho.provider@kasihub.co.za",
                "hashed-secret",
                Role.SERVICE_PROVIDER
        ));

        Listing activeBackroom = ListingFactory.createListing(
                provider,
                Category.BACKROOM,
                "Spacious Tiled Backroom",
                "Near main taxi route with secure parking",
                250000L,
                "27821234567",
                -26.2361,
                27.9345,
                "Orlando East, Soweto",
                1,
                geometryFactory
        );

        Listing inactiveBackroom = ListingFactory.createListing(
                provider,
                Category.BACKROOM,
                "Rented Backroom",
                "Currently occupied",
                200000L,
                "27821234567",
                -26.2370,
                27.9350,
                "Orlando East, Soweto",
                1,
                geometryFactory
        );
        inactiveBackroom.setActive(false);

        Listing savedActive = listingRepository.save(activeBackroom);
        listingRepository.save(inactiveBackroom);
        listingRepository.flush();

        Optional<Listing> loaded = listingRepository.findByIdWithProvider(savedActive.getId());
        assertThat(loaded).isPresent();
        assertThat(loaded.get().getProvider().getUserId()).isEqualTo(provider.getUserId());
        assertThat(loaded.get().getProvider().getFullName()).isEqualTo("Sipho Khumalo");
        assertThat(loaded.get().getLocation()).isNotNull();
        assertThat(loaded.get().getLocation().getSRID()).isEqualTo(4326);
        assertThat(loaded.get().getLocation().getX()).isEqualTo(27.9345);
        assertThat(loaded.get().getLocation().getY()).isEqualTo(-26.2361);
        assertThat(loaded.get().isActive()).isTrue();

        List<Listing> byProvider = listingRepository.findByProviderId(provider.getUserId());
        assertThat(byProvider).hasSize(2);

        long activeBackroomCount = listingRepository.countActiveByCategory(Category.BACKROOM);
        assertThat(activeBackroomCount).isEqualTo(1L);

        assertThat(userRepository.findByPhoneNumber("0821234567")).isPresent();
    }
}
