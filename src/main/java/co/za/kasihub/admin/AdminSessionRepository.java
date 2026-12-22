package co.za.kasihub.admin;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AdminSessionRepository extends JpaRepository<AdminSession, UUID> {

    @Query("""
            SELECT s FROM AdminSession s
            JOIN FETCH s.admin a
            WHERE s.tokenHash = :tokenHash
              AND s.revokedAt IS NULL
              AND s.expiresAt > :now
              AND a.active = true
            """)
    Optional<AdminSession> findActiveSessionWithAdmin(
            @Param("tokenHash") String tokenHash,
            @Param("now") Instant now
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE AdminSession s
            SET s.revokedAt = :now
            WHERE s.tokenHash = :tokenHash
              AND s.revokedAt IS NULL
            """)
    int revokeByTokenHash(@Param("tokenHash") String tokenHash, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE AdminSession s
            SET s.revokedAt = :now
            WHERE s.admin.id = :adminId
              AND s.revokedAt IS NULL
            """)
    int revokeAllForAdmin(@Param("adminId") UUID adminId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM AdminSession s WHERE s.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
