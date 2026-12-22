package co.za.kasihub.messaging;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface MessageReceiptRepository extends JpaRepository<MessageReceipt, UUID> {

    @Query("""
            SELECT r FROM MessageReceipt r
            WHERE r.message.id IN :messageIds
            """)
    List<MessageReceipt> findByMessageIds(@Param("messageIds") Collection<UUID> messageIds);

    @Query("""
            SELECT COUNT(r) FROM MessageReceipt r
            WHERE r.recipient.userId = :recipientId
              AND r.readAt IS NULL
              AND r.message.deletedAt IS NULL
            """)
    long countTotalUnreadForRecipient(@Param("recipientId") UUID recipientId);

    @Query("""
            SELECT r.message.conversation.id, COUNT(r)
            FROM MessageReceipt r
            WHERE r.recipient.userId = :recipientId
              AND r.readAt IS NULL
              AND r.message.deletedAt IS NULL
              AND r.message.conversation.id IN :conversationIds
            GROUP BY r.message.conversation.id
            """)
    List<Object[]> countUnreadByConversationForRecipient(
            @Param("recipientId") UUID recipientId,
            @Param("conversationIds") Collection<UUID> conversationIds
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE MessageReceipt r
            SET r.deliveredAt = COALESCE(r.deliveredAt, :timestamp)
            WHERE r.recipient.userId = :recipientId
              AND r.deliveredAt IS NULL
              AND r.message.conversation.id = :conversationId
            """)
    int markConversationDelivered(
            @Param("conversationId") UUID conversationId,
            @Param("recipientId") UUID recipientId,
            @Param("timestamp") Instant timestamp
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE MessageReceipt r
            SET r.deliveredAt = COALESCE(r.deliveredAt, :timestamp),
                r.readAt = :timestamp
            WHERE r.recipient.userId = :recipientId
              AND r.readAt IS NULL
              AND r.message.conversation.id = :conversationId
            """)
    int markConversationRead(
            @Param("conversationId") UUID conversationId,
            @Param("recipientId") UUID recipientId,
            @Param("timestamp") Instant timestamp
    );
}
