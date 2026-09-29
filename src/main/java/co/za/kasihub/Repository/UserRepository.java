package co.za.kasihub.Repository;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);
    Optional<User> findByRole(Role role);

    boolean existsByEmail(String email);

    @Modifying
    @Query("UPDATE User u SET u.hashedPassword = :hashedPassword WHERE u.email = :email")
    int updatePasswordByEmail(String email, String hashedPassword);
}

