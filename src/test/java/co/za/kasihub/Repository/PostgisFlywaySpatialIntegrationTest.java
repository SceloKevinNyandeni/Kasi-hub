package co.za.kasihub.Repository;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end PostgreSQL + PostGIS + Flyway integration test.
 * Verifies V1..V4 migrations, PostGIS ST_DWithin / ST_Distance ordering,
 * bounded LIMIT/OFFSET pagination, active-only filtering, and GROUP BY category counts.
 * Automatically skipped when no Docker daemon is reachable.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.baseline-on-migrate=true",
        "spring.flyway.baseline-version=0",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.docker.compose.enabled=false"
})
class PostgisFlywaySpatialIntegrationTest {

    private static final DockerImageName POSTGIS_IMAGE = DockerImageName
            .parse("postgis/postgis:17-3.5-alpine")
            .asCompatibleSubstituteFor("postgres");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer(POSTGIS_IMAGE)
            .withDatabaseName("kasi_hub_test")
            .withUsername("kasihub_test")
            .withPassword("kasihub_test")
            .withInitScript("sql/test-init-users.sql");

    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);

    @Autowired
    private Flyway flyway;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ListingRepository listingRepository;

    private User provider;

    @BeforeEach
    void setUp() {
        listingRepository.deleteAll();
        userRepository.deleteAll();

        User user = new User();
        user.setFullName("Spatial Provider");
        user.setEmail("spatial-provider@kasihub.co.za");
        user.setPhoneNumber("0821234567");
        user.setHashedPassword("$2a$10$dummyhashedpasswordvalueforintegrationtest");
        user.setUserRole(Role.SERVICE_PROVIDER);
        user.setCreatedAt(Instant.now());
        provider = userRepository.save(user);
    }

    @Test
    void flywayMigrations_v1ThroughV4ExecuteSuccessfullyOnPostgis() {
        List<String> appliedVersions = Arrays.stream(flyway.info().applied())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toList();

        assertThat(appliedVersions).contains("1", "2", "3", "4", "5", "6", "7");
    }

    @Test
    void nearbySpatialQueries_filterByRadiusOrderByDistancePaginateAndExcludeInactive() {
        // Search origin: Orlando East, Soweto (-26.2361, 27.9345)
        double originLat = -26.2361;
        double originLng = 27.9345;

        // ~0.2 km away (closest)
        Listing nearest = saveListing("Nearest Scholar Lift", Category.SCHOOL_TRANSPORT, -26.2375, 27.9350, true);
        // ~1.4 km away (second)
        Listing mid = saveListing("Midrange Backroom", Category.BACKROOM, -26.2480, 27.9390, true);
        // ~2.8 km away (third, still within 5 km)
        Listing edge = saveListing("Edge Scholar Lift", Category.SCHOOL_TRANSPORT, -26.2600, 27.9420, true);
        // ~0.1 km away but INACTIVE (must be excluded)
        saveListing("Paused Listing", Category.SCHOOL_TRANSPORT, -26.2365, 27.9346, false);
        // ~60 km away in Pretoria (outside 5 km radius)
        saveListing("Pretoria Listing", Category.SCHOOL_TRANSPORT, -25.7479, 28.2293, true);

        // Page 0, size 2 -> nearest then mid
        List<Listing> page0 = listingRepository.findNearbyListingsPaged(originLat, originLng, 5000.0, 2, 0);
        assertThat(page0).extracting(Listing::getId)
                .containsExactly(nearest.getId(), mid.getId());

        // Page 1, size 2 -> edge only
        List<Listing> page1 = listingRepository.findNearbyListingsPaged(originLat, originLng, 5000.0, 2, 2);
        assertThat(page1).extracting(Listing::getId)
                .containsExactly(edge.getId());

        // Category-filtered nearby query -> only active SCHOOL_TRANSPORT within 5 km
        List<Listing> schoolOnly = listingRepository.findNearbyListingsByCategoryPaged(
                originLat, originLng, 5000.0, Category.SCHOOL_TRANSPORT.name(), 10, 0);
        assertThat(schoolOnly).extracting(Listing::getId)
                .containsExactly(nearest.getId(), edge.getId());

        // Single-query GROUP BY category count (excludes inactive listing)
        Map<Category, Long> groupedCounts = listingRepository.countActiveGroupedByCategory().stream()
                .collect(Collectors.toMap(row -> (Category) row[0], row -> ((Number) row[1]).longValue()));
        assertThat(groupedCounts)
                .containsEntry(Category.SCHOOL_TRANSPORT, 3L) // nearest + edge + Pretoria (all active)
                .containsEntry(Category.BACKROOM, 1L)
                .doesNotContainKey(Category.DAYCARE);
    }

    private Listing saveListing(String title, Category category, double lat, double lng, boolean active) {
        Point point = GEOMETRY_FACTORY.createPoint(new Coordinate(lng, lat));
        point.setSRID(4326);

        Listing listing = new Listing();
        listing.setProvider(provider);
        listing.setCategory(category);
        listing.setTitle(title);
        listing.setDescription("PostGIS spatial integration test listing");
        listing.setPriceCents(50000L);
        listing.setWhatsappNumber("27821234567");
        listing.setLocation(point);
        listing.setAddressText("Soweto, Johannesburg");
        listing.setCapacity(4);
        listing.setActive(active);
        return listingRepository.save(listing);
    }
}
