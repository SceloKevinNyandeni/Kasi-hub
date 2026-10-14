package co.za.kasihub.Service;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface IUserService extends IService<User, UUID> {
    User findByEmail(String email);
    User findByUsername(String fullName);
    User findById(UUID Id);
    User findByRole(Role role);
    User findByDateCreated(Instant dateCreated);
    boolean existsByEmail(String email);
    List<User> getAll();
    User registerUser(String fullName, String phoneNumber, String email, String hashedPassword, Role userRole);
}
