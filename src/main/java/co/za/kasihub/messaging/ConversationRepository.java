package co.za.kasihub.messaging;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    @Query("""
            SELECT c FROM Conversation c
            JOIN FETCH c.customer
            JOIN FETCH c.serviceProvider
            LEFT JOIN FETCH c.listing
            WHERE c.customer.userId = :customerId
              AND c.serviceProvider.userId = :providerId
              AND c.listing.id = :listingId
            """)
    Optional<Conversation> findByCustomerAndProviderAndListing(
            @Param("customerId") UUID customerId,
            @Param("providerId") UUID providerId,
            @Param("listingId") UUID listingId
    );

    @Query("""
            SELECT c FROM Conversation c
            JOIN FETCH c.customer
            JOIN FETCH c.serviceProvider
            LEFT JOIN FETCH c.listing
            WHERE c.id = :conversationId
            """)
    Optional<Conversation> findByIdWithParticipants(@Param("conversationId") UUID conversationId);

    @Query(
            value = """
                    SELECT c FROM Conversation c
                    JOIN FETCH c.customer
                    JOIN FETCH c.serviceProvider
                    LEFT JOIN FETCH c.listing
                    WHERE c.customer.userId = :userId OR c.serviceProvider.userId = :userId
                    ORDER BY COALESCE(c.lastMessageAt, c.createdAt) DESC, c.createdAt DESC
                    """,
            countQuery = """
                    SELECT COUNT(c) FROM Conversation c
                    WHERE c.customer.userId = :userId OR c.serviceProvider.userId = :userId
                    """
    )
    Page<Conversation> findForParticipant(@Param("userId") UUID userId, Pageable pageable);

    @Query("""
            SELECT CASE WHEN COUNT(c) > 0 THEN true ELSE false END
            FROM Conversation c
            WHERE c.id = :conversationId
              AND (c.customer.userId = :userId OR c.serviceProvider.userId = :userId)
            """)
    boolean isParticipant(@Param("conversationId") UUID conversationId, @Param("userId") UUID userId);

    @Query("SELECT c FROM Conversation c WHERE c.customer.userId = :userId OR c.serviceProvider.userId = :userId")
    List<Conversation> findAllForUser(@Param("userId") UUID userId);
}
