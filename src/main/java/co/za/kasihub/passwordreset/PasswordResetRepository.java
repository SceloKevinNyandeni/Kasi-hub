package co.za.kasihub.passwordreset;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetRepository extends JpaRepository<PasswordResetRequest, UUID> {

    @Query("""
            SELECT r FROM PasswordResetRequest r
            JOIN FETCH r.user
            WHERE r.user.userId = :userId
              AND r.usedAt IS NULL
            ORDER BY r.createdAt DESC
            """)
    java.util.List<PasswordResetRequest> findActiveByUserId(@Param("userId") UUID userId);

    @Query("""
            SELECT r FROM PasswordResetRequest r
            JOIN FETCH r.user
            WHERE r.resetTokenHash = :resetTokenHash
              AND r.usedAt IS NULL
            """)
    Optional<PasswordResetRequest> findActiveByResetTokenHash(@Param("resetTokenHash") String resetTokenHash);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PasswordResetRequest r
            SET r.usedAt = :now,
                r.resetTokenHash = NULL
            WHERE r.user.userId = :userId
              AND r.usedAt IS NULL
            """)
    int invalidateOutstandingForUser(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM PasswordResetRequest r
            WHERE r.expiresAt < :cutoff
               OR (r.usedAt IS NOT NULL AND r.usedAt < :cutoff)
            """)
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM PasswordResetRequest r WHERE r.user.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
