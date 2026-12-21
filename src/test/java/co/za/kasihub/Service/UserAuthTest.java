package co.za.kasihub.Service;

import co.za.kasihub.Domain.AvatarCatalog;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.Service.implementation.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAuthTest {

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        userService = new UserService(userRepository, passwordEncoder);
    }

    @Test
    void registerAndAuthenticate_handlesMixedCaseEmailsAndBcryptMatching() {
        when(userRepository.existsByEmailIgnoreCase("thabo@kasihub.co.za")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getUserId() == null) u.setUserId(UUID.randomUUID());
            return u;
        });

        User registered = userService.registerUser(
                "Thabo Mokoena",
                "0721234567",
                "  Thabo@KasiHub.co.za ",
                "Secret123!",
                Role.SERVICE_PROVIDER
        );

        assertThat(registered.getEmail()).isEqualTo("thabo@kasihub.co.za");
        assertThat(registered.getHashedPassword()).startsWith("$2");

        when(userRepository.findByEmailIgnoreCase("thabo@kasihub.co.za"))
                .thenReturn(Optional.of(registered));

        User authed = userService.authenticate("THABO@KASIHUB.CO.ZA", "Secret123!");
        assertThat(authed).isNotNull();
        assertThat(authed.getUserId()).isEqualTo(registered.getUserId());

        assertThat(userService.authenticate("thabo@kasihub.co.za", "WrongPass")).isNull();
    }

    @Test
    void authenticate_rejectsLegacyPlaintextPasswords() {
        User plaintextUser = new User();
        plaintextUser.setUserId(UUID.randomUUID());
        plaintextUser.setEmail("legacy@kasihub.co.za");
        plaintextUser.setHashedPassword("PlainTextPass123!");
        plaintextUser.setUserRole(Role.USER);

        when(userRepository.findByEmailIgnoreCase("legacy@kasihub.co.za"))
                .thenReturn(Optional.of(plaintextUser));

        assertThat(userService.authenticate("legacy@kasihub.co.za", "PlainTextPass123!")).isNull();
    }

    @Test
    void updateProfile_updatesOnlyFullNameAndAvatarId() {
        UUID id = UUID.randomUUID();
        User existing = new User();
        existing.setUserId(id);
        existing.setFullName("Old Name");
        existing.setEmail("owner@kasihub.co.za");
        existing.setPhoneNumber("0721234567");
        existing.setUserRole(Role.SERVICE_PROVIDER);

        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User updated = userService.updateProfile(id, "  New Name  ", "animal-2");
        assertThat(updated.getFullName()).isEqualTo("New Name");
        assertThat(updated.getAvatarId()).isEqualTo("animal-2");
        assertThat(updated.getEmail()).isEqualTo("owner@kasihub.co.za");
        assertThat(updated.getPhoneNumber()).isEqualTo("0721234567");
        assertThat(updated.getUserRole()).isEqualTo(Role.SERVICE_PROVIDER);
    }

    @Test
    void updateProfile_enforcesStrictAvatarAllowlistForAll18Avatars() {
        UUID id = UUID.randomUUID();
        User existing = new User();
        existing.setUserId(id);
        existing.setFullName("Member");
        existing.setEmail("member@kasihub.co.za");
        existing.setUserRole(Role.USER);

        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // Every avatar in the 18-avatar allowlist (including new 4-6 entries) is accepted
        for (String validId : AvatarCatalog.VALID_AVATAR_IDS) {
            User saved = userService.updateProfile(id, "Member", validId);
            assertThat(saved.getAvatarId()).isEqualTo(validId);
        }

        // Clearing avatar back to initials (null / blank) is permitted
        assertThat(userService.updateProfile(id, "Member", null).getAvatarId()).isNull();
        assertThat(userService.updateProfile(id, "Member", "   ").getAvatarId()).isNull();

        // Out-of-range or arbitrary avatar IDs are strictly rejected
        for (String invalidId : new String[]{"male-0", "male-7", "female-9", "animal-10", "custom-avatar", "../evil"}) {
            assertThatThrownBy(() -> userService.updateProfile(id, "Member", invalidId))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Invalid avatar selection.");
        }
    }

    @Test
    void updateProfile_validatesSingleWordCustomAvatarNameWithoutSpacesOrEmojis() {
        UUID id = UUID.randomUUID();
        User existing = new User();
        existing.setUserId(id);
        existing.setFullName("Member");
        existing.setEmail("member@kasihub.co.za");
        existing.setUserRole(Role.USER);

        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // Valid single-word names using alphabets, characters, and numbers
        for (String validName : new String[]{"Ace", "Kasi_01!", "Nova-99", "Hero#7", "Z3ro.X"}) {
            User saved = userService.updateProfile(id, "Member", "animal-4", validName);
            assertThat(saved.getAvatarId()).isEqualTo("animal-4");
            assertThat(saved.getAvatarName()).isEqualTo(validName);
        }

        // Clearing avatar also clears avatarName
        User cleared = userService.updateProfile(id, "Member", null, "Ace");
        assertThat(cleared.getAvatarId()).isNull();
        assertThat(cleared.getAvatarName()).isNull();

        // Reject spaces (two words or padding), emojis, and > 30 chars
        for (String invalidName : new String[]{
                "My Avatar",
                " Ace",
                "Ace ",
                "Nova🔥",
                "🦁",
                "Cool😊1",
                "a".repeat(31)
        }) {
            assertThatThrownBy(() -> userService.updateProfile(id, "Member", "animal-4", invalidName))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("one word");
        }
    }
}
