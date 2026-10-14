package co.za.kasihub.Service.implementation;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.IUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
public class UserService implements IUserService{

    private final UserRepository userRepository;

    @Autowired
    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public User create(User user) {
        if(user.getCreatedAt() == null){
            user.setCreatedAt(java.time.Instant.now());
        }
        return userRepository.save(user);
    }

    @Override
    public User findByEmail(String email) {
        return userRepository.findByEmail(email).orElse(null);
    }

    @Override
    public User findByUsername(String fullName) {
        return userRepository.findByEmail(fullName).orElse(null);
    }

    @Override
    public User read(UUID Id) {
        return userRepository.findById(Id).orElse(null);
    }

    @Override
    public User update(User user) {
        return userRepository.save(user);
    }

    @Override
    public User read(Role role){
        return userRepository.findByRole(role).orElse(null);
    }

    @Override
    public User findByDateCreated(Instant dateCreated) {
        return userRepository.findAll().stream()
                .filter(User -> User.getCreatedAt().equals(dateCreated))
                .findFirst()
                .orElse(null);
    }

    @Override
    public User findById(UUID Id) {
        return userRepository.findById(Id).orElse(null);
    }

    @Override
    public User findByRole(Role role) {
        return userRepository.findByRole(role).orElse(null);
    }

    @Override
    public boolean existsByEmail(String email) {
        return userRepository.existsByEmail(email);
    }

    @Override
    public void delete(UUID Id) {
        userRepository.deleteById(Id);
    }

    @Override
    public java.util.List<User> getAll() {
        return userRepository.findAll();
    }

    public User registerUser(String fullName, String phoneNumber, String email, String hashedPassword, Role userRole) {
        User user = new User();
        user.setFullName(fullName);
        user.setPhoneNumber(phoneNumber);
        user.setEmail(email);
        user.setHashedPassword(hashedPassword);
        user.setUserRole(userRole);
        user.setCreatedAt(Instant.now());
        return userRepository.save(user);
    }

}
