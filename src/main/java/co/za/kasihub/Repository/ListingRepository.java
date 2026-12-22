package co.za.kasihub.Repository;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ListingRepository extends JpaRepository<Listing, UUID> {

    @Query(
            value = """
                    SELECT l.*
                    FROM listings l
                    WHERE l.is_active = true
                      AND ST_DWithin(
                          l.location::geography,
                          ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                          :radius
                      )
                    ORDER BY ST_Distance(
                        l.location::geography,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                    ) ASC
                    LIMIT :limit OFFSET :offset
                    """,
            nativeQuery = true
    )
    List<Listing> findNearbyListingsPaged(
            @Param("lat") double lat,
            @Param("lng") double lng,
            @Param("radius") double radiusMeters,
            @Param("limit") int limit,
            @Param("offset") int offset
    );

    @Query(
            value = """
                    SELECT l.*
                    FROM listings l
                    WHERE l.is_active = true
                      AND ST_DWithin(
                          l.location::geography,
                          ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                          :radius
                      )
                    ORDER BY ST_Distance(
                        l.location::geography,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                    ) ASC
                    LIMIT 100
                    """,
            nativeQuery = true
    )
    List<Listing> findNearbyListings(
            @Param("lat") double lat,
            @Param("lng") double lng,
            @Param("radius") double radiusMeters
    );

    @Query(
            value = """
                    SELECT l.*
                    FROM listings l
                    WHERE l.is_active = true
                      AND l.category = :category
                      AND ST_DWithin(
                          l.location::geography,
                          ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                          :radius
                      )
                    ORDER BY ST_Distance(
                        l.location::geography,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                    ) ASC
                    LIMIT :limit OFFSET :offset
                    """,
            nativeQuery = true
    )
    List<Listing> findNearbyListingsByCategoryPaged(
            @Param("lat") double lat,
            @Param("lng") double lng,
            @Param("radius") double radiusMeters,
            @Param("category") String category,
            @Param("limit") int limit,
            @Param("offset") int offset
    );

    @Query(
            value = """
                    SELECT l.*
                    FROM listings l
                    WHERE l.is_active = true
                      AND l.category = :category
                      AND ST_DWithin(
                          l.location::geography,
                          ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                          :radius
                      )
                    ORDER BY ST_Distance(
                        l.location::geography,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                    ) ASC
                    LIMIT 100
                    """,
            nativeQuery = true
    )
    List<Listing> findNearbyListingsByCategory(
            @Param("lat") double lat,
            @Param("lng") double lng,
            @Param("radius") double radiusMeters,
            @Param("category") String category
    );

    @Query("SELECT l FROM Listing l JOIN FETCH l.provider WHERE l.provider.userId = :providerId ORDER BY l.createdAt DESC")
    List<Listing> findByProviderId(@Param("providerId") UUID providerId);

    @Query("SELECT COUNT(l) FROM Listing l WHERE l.category = :category AND l.isActive = true")
    long countActiveByCategory(@Param("category") Category category);

    @Query("SELECT l.category, COUNT(l) FROM Listing l WHERE l.isActive = true GROUP BY l.category")
    List<Object[]> countActiveGroupedByCategory();

    long countByIsActiveTrue();

    long countByIsActiveFalse();

    @Query("SELECT l FROM Listing l JOIN FETCH l.provider WHERE l.id = :id")
    Optional<Listing> findByIdWithProvider(@Param("id") UUID id);
}
