package co.za.kasihub.Repository;

import co.za.kasihub.Domain.SavedListing;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface SavedListingRepository extends JpaRepository<SavedListing, UUID> {

    @Query("""
            SELECT sl
            FROM SavedListing sl
            JOIN FETCH sl.listing l
            JOIN FETCH l.provider
            WHERE sl.user.userId = :userId
              AND l.isActive = true
            ORDER BY sl.createdAt DESC
            """)
    List<SavedListing> findActiveSavedByUserId(@Param("userId") UUID userId);

    @Query("""
            SELECT sl.listing.id
            FROM SavedListing sl
            WHERE sl.user.userId = :userId
              AND sl.listing.isActive = true
            ORDER BY sl.createdAt DESC
            """)
    List<UUID> findActiveSavedListingIdsByUserId(@Param("userId") UUID userId);

    boolean existsByUserUserIdAndListingId(UUID userId, UUID listingId);

    void deleteByUserUserIdAndListingId(UUID userId, UUID listingId);

    void deleteAllByUserUserId(UUID userId);
}
