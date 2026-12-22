package co.za.kasihub.Service.implementation;

import co.za.kasihub.Domain.AvatarCatalog;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Factory.UserFactory;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.SavedListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.IUserService;
import co.za.kasihub.messaging.ConversationRepository;
import co.za.kasihub.passwordreset.PasswordResetRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class UserService implements IUserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ListingRepository listingRepository;
    private final SavedListingRepository savedListingRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final ConversationRepository conversationRepository;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.listingRepository = null;
        this.savedListingRepository = null;
        this.passwordResetRepository = null;
        this.conversationRepository = null;
    }

    @Autowired
    public UserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            ObjectProvider<ListingRepository> listingRepositoryProvider,
            ObjectProvider<SavedListingRepository> savedListingRepositoryProvider,
            ObjectProvider<PasswordResetRepository> passwordResetRepositoryProvider,
            ObjectProvider<ConversationRepository> conversationRepositoryProvider
    ) {
        this.passwordEncoder = passwordEncoder;
        this.userRepository = userRepository;
        this.listingRepository = listingRepositoryProvider.getIfAvailable();
        this.savedListingRepository = savedListingRepositoryProvider.getIfAvailable();
        this.passwordResetRepository = passwordResetRepositoryProvider.getIfAvailable();
        this.conversationRepository = conversationRepositoryProvider.getIfAvailable();
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isBcryptHash(String value) {
        return value != null
                && value.length() >= 59
                && (value.startsWith("$2a$") || value.startsWith("$2b$") || value.startsWith("$2y$"));
    }

    @Override
    @Transactional
    public User create(User user) {
        if (user.getEmail() != null) {
            user.setEmail(normalizeEmail(user.getEmail()));
        }
        if (user.getHashedPassword() != null && !isBcryptHash(user.getHashedPassword())) {
            user.setHashedPassword(passwordEncoder.encode(user.getHashedPassword()));
        }
        if (user.getCreatedAt() == null) {
            user.setCreatedAt(Instant.now());
        }
        return userRepository.save(user);
    }

    @Override
    public User findByEmail(String email) {
        String normalized = normalizeEmail(email);
        if (normalized == null || normalized.isEmpty()) {
            return null;
        }
        return userRepository.findByEmailIgnoreCase(normalized).orElse(null);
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
        if (user.getEmail() != null) {
            user.setEmail(normalizeEmail(user.getEmail()));
        }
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
        String normalized = normalizeEmail(email);
        if (normalized == null || normalized.isEmpty()) {
            return false;
        }
        return userRepository.existsByEmailIgnoreCase(normalized);
    }

    @Override
    @Transactional
    public void delete(UUID Id) {
        userRepository.deleteById(Id);
    }

    @Override
    public List<User> getAll() {
        return userRepository.findAll();
    }

    @Override
    @Transactional
    public User registerUser(String fullName, String phoneNumber, String email, String rawPassword, Role userRole) {
        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail == null || normalizedEmail.isEmpty()) {
            throw new IllegalArgumentException("Email address is required.");
        }
        if (rawPassword == null || rawPassword.length() < 8 || rawPassword.length() > 128) {
            throw new IllegalArgumentException("Password must be between 8 and 128 characters long.");
        }
        String trimmedName = fullName == null ? "" : fullName.trim();
        if (trimmedName.length() < 2 || trimmedName.length() > 100) {
            throw new IllegalArgumentException("Full name must be between 2 and 100 characters.");
        }
        String cleanedPhone = phoneNumber == null ? "" : phoneNumber.replaceAll("\\s+", "");
        if (!cleanedPhone.matches("^(\\+27|0)[6-8][0-9]{8}$")) {
            throw new IllegalArgumentException("Use a valid South African mobile number (e.g. 0721234567 or +27721234567).");
        }
        if (userRole == Role.ADMIN) {
            throw new IllegalArgumentException("Administrator accounts cannot be created through public registration.");
        }
        if (existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("Email already in use: " + normalizedEmail);
        }

        String encodedPassword = passwordEncoder.encode(rawPassword);
        Role effectiveRole = userRole != null ? userRole : Role.USER;
        User user = UserFactory.createUser(
                trimmedName,
                cleanedPhone,
                normalizedEmail,
                encodedPassword,
                effectiveRole
        );
        return userRepository.save(user);
    }

    @Override
    @Transactional
    public User authenticate(String email, String rawPassword) {
        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail == null || normalizedEmail.isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            return null;
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null || user.getHashedPassword() == null || user.getHashedPassword().isBlank()) {
            return null;
        }
        // Administrators must authenticate exclusively through the dedicated Admin Portal
        if (user.getUserRole() == Role.ADMIN) {
            return null;
        }

        String storedPassword = user.getHashedPassword();
        if (!isBcryptHash(storedPassword)) {
            return null;
        }
        return passwordEncoder.matches(rawPassword, storedPassword) ? user : null;
    }

    @Override
    @Transactional
    public User updateProfile(UUID userId, String fullName, String avatarId) {
        return updateProfile(userId, fullName, avatarId, null);
    }

    @Override
    @Transactional
    public User updateProfile(UUID userId, String fullName, String avatarId, String avatarName) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }
        String trimmedName = fullName == null ? "" : fullName.trim();
        if (trimmedName.length() < 2 || trimmedName.length() > 100) {
            throw new IllegalArgumentException("Full name must be between 2 and 100 characters.");
        }

        String normalizedAvatar = AvatarCatalog.normalize(avatarId);
        if (!AvatarCatalog.isValid(normalizedAvatar)) {
            throw new IllegalArgumentException("Invalid avatar selection.");
        }

        if (!AvatarCatalog.isValidAvatarName(avatarName)) {
            throw new IllegalArgumentException(
                    "Avatar name must be one word (1-30 letters, numbers, or standard characters) with no spaces or emojis."
            );
        }
        String normalizedAvatarName = normalizedAvatar == null
                ? null
                : AvatarCatalog.normalizeAvatarName(avatarName);

        User existing = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User account not found."));
        existing.setFullName(trimmedName);
        existing.setAvatarId(normalizedAvatar);
        existing.setAvatarName(normalizedAvatarName);
        return userRepository.save(existing);
    }

    @Override
    @Transactional
    public boolean updatePassword(String email, String newRawPassword) {
        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail == null || normalizedEmail.isEmpty() || newRawPassword == null || newRawPassword.length() < 8) {
            return false;
        }
        String encodedPassword = passwordEncoder.encode(newRawPassword);
        int updatedRows = userRepository.updatePasswordByEmail(normalizedEmail, encodedPassword);
        return updatedRows > 0;
    }

    @Override
    @Transactional
    public void deleteOwnAccount(UUID userId, String currentPassword) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user ID is required.");
        }
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new IllegalArgumentException("Current password is required to confirm account deletion.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User account not found."));
        if (user.getUserRole() == Role.ADMIN) {
            throw new IllegalArgumentException("Administrator accounts cannot be deleted through the user endpoint.");
        }
        if (!isBcryptHash(user.getHashedPassword()) || !passwordEncoder.matches(currentPassword, user.getHashedPassword())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }

        if (conversationRepository != null) {
            conversationRepository.deleteAll(conversationRepository.findAllForUser(userId));
        }
        if (savedListingRepository != null) {
            savedListingRepository.deleteAllByUserUserId(userId);
        }
        if (listingRepository != null) {
            listingRepository.deleteAll(listingRepository.findByProviderId(userId));
        }
        if (passwordResetRepository != null) {
            passwordResetRepository.deleteAllByUserId(userId);
        }
        userRepository.delete(user);
    }
}
