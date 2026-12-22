package co.za.kasihub.messaging;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MessageRepository extends JpaRepository<Message, UUID> {

    @Query(
            value = """
                    SELECT m FROM Message m
                    JOIN FETCH m.sender
                    WHERE m.conversation.id = :conversationId
                      AND m.deletedAt IS NULL
                    ORDER BY m.createdAt DESC, m.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(m) FROM Message m
                    WHERE m.conversation.id = :conversationId
                      AND m.deletedAt IS NULL
                    """
    )
    Page<Message> findPageByConversationId(@Param("conversationId") UUID conversationId, Pageable pageable);

    @Query("""
            SELECT m FROM Message m
            JOIN FETCH m.sender
            WHERE m.conversation.id = :conversationId
              AND m.deletedAt IS NULL
              AND m.createdAt > :after
            ORDER BY m.createdAt ASC, m.id ASC
            """)
    List<Message> findNewerMessages(
            @Param("conversationId") UUID conversationId,
            @Param("after") Instant after
    );

    @Query("""
            SELECT m FROM Message m
            JOIN FETCH m.sender
            WHERE m.conversation.id = :conversationId
              AND m.sender.userId = :senderId
              AND m.clientMessageId = :clientMessageId
            """)
    Optional<Message> findByClientMessageId(
            @Param("conversationId") UUID conversationId,
            @Param("senderId") UUID senderId,
            @Param("clientMessageId") String clientMessageId
    );

    @Query("""
            SELECT m FROM Message m
            JOIN FETCH m.sender
            WHERE m.conversation.id IN :conversationIds
              AND m.deletedAt IS NULL
              AND m.createdAt = (
                  SELECT MAX(m2.createdAt) FROM Message m2
                  WHERE m2.conversation.id = m.conversation.id
                    AND m2.deletedAt IS NULL
              )
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    List<Message> findLatestMessagesForConversations(@Param("conversationIds") Collection<UUID> conversationIds);
}
