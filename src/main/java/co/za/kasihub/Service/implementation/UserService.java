package co.za.kasihub.Service.implementation;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;

import co.za.kasihub.Factory.UserFactory;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.IUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class UserService implements IUserService{

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        this.userRepository = userRepository;
    }

    @Override
    @Transactional
    public User create(User user) {
        if(user.getCreatedAt() == null){
            user.setCreatedAt(Instant.now());
        }
        return userRepository.save(user);
    }

    @Override
    public User findByEmail(String email) {
        return userRepository.findByEmail(email).orElse(null);
    }

    @Override
    public User findByFullName(String fullName) {
        return userRepository.findByFullName(fullName).orElse(null);
    }

    @Override
    public User read(UUID Id) {
        return userRepository.findById(Id).orElse(null);
    }

    @Override
    @Transactional
    public User update(User user) {
        return userRepository.save(user);
    }

    @Override
    public List<User> findByDateCreated(Instant start, Instant end) {
        return userRepository.findByCreatedAtBetween(start, end);
    }

    @Override
    public User findById(UUID Id) {
        return userRepository.findById(Id).orElse(null);
    }

    @Override
    public List<User> findByUserRole(Role userRole) {
        return userRepository.findByUserRole(userRole);
    }

    @Override
    public boolean existsByEmail(String email) {
        return userRepository.existsByEmail(email);
    }

    @Override
    @Transactional
    public void delete(UUID Id) {
        userRepository.deleteById(Id);
    }

    @Override
    public java.util.List<User> getAll() {
        return userRepository.findAll();
    }

    @Override
    @Transactional
    public User registerUser(String fullName, String phoneNumber, String email, String rawPassword, Role userRole) {
        if (existsByEmail(email)) {
            throw new IllegalArgumentException("Email already in use: " + email);
        }

        String encodedPassword = passwordEncoder.encode(rawPassword);
        User user = UserFactory.createUser(fullName, phoneNumber, email, encodedPassword, userRole);
        return userRepository.save(user);
    }

    @Override
    @Transactional
    public boolean updatePassword(String email, String newRawPassword) {
        String encodedPassword = passwordEncoder.encode(newRawPassword);
        int updatedRows = userRepository.updatePasswordByEmail(email, encodedPassword);
        return updatedRows > 0;
    }

}
