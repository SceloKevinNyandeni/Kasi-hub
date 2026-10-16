package co.za.kasihub.Service;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface IUserService extends IService<User, UUID> {
    User findByEmail(String email);
    User findByFullName(String fullName);
    User findById(UUID Id);
    List<User> findByUserRole(Role userRole);
    List<User> findByDateCreated(Instant start, Instant end);
    boolean existsByEmail(String email);
    List<User> getAll();
    User registerUser(String fullName, String phoneNumber, String email, String rawPassword, Role userRole);
    boolean updatePassword(String email, String newRawPasword);
}
