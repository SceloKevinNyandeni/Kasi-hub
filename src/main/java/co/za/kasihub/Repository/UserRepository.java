package co.za.kasihub.Repository;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByPhoneNumber(String phoneNumber);
    Optional<User> findByFullName(String fullName);
    List<User> findByUserRole(Role userRole);
    List<User> findByCreatedAtBetween(Instant start, Instant end);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
    long countByUserRole(Role userRole);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE User u SET u.hashedPassword = :hashedPassword WHERE LOWER(u.email) = LOWER(:email)")
    int updatePasswordByEmail(@Param("email") String email, @Param("hashedPassword") String hashedPassword);
}
