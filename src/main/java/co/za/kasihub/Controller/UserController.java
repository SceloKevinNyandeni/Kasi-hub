package co.za.kasihub.Controller;

import co.za.kasihub.DTO.RequestRegistration;
import co.za.kasihub.DTO.UpdatePasswordRequest;
import co.za.kasihub.DTO.UserResponseDTO;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Service.IUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final IUserService userService;

    @Autowired
    public UserController(IUserService userService) {
        this.userService = userService;
    }

    // 1. Register a new user via Factory + PasswordEncoder
    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@RequestBody RequestRegistration request) {
        try {
            User createdUser = userService.registerUser(
                    request.getFullName(),
                    request.getPhoneNumber(),
                    request.getEmail(),
                    request.getPassword(),
                    request.getUserRole()
            );
            if (createdUser == null) {
                return ResponseEntity.badRequest().body("User registration failed validation.");
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(UserResponseDTO.fromEntity(createdUser));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }

    // 2. Create user (IService.create)
    @PostMapping
    public ResponseEntity<UserResponseDTO> create(@RequestBody User user) {
        User createdUser = userService.create(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponseDTO.fromEntity(createdUser));
    }

    // 3. Get all users (IUserService.getAll)
    @GetMapping
    public ResponseEntity<List<UserResponseDTO>> getAll() {
        List<UserResponseDTO> users = userService.getAll()
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 4. Get user by ID (IService.read / IUserService.findById)
    @GetMapping("/{id}")
    public ResponseEntity<UserResponseDTO> getById(@PathVariable UUID id) {
        User user = userService.findById(id);
        if (user == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 5. Find user by Email (IUserService.findByEmail)
    @GetMapping("/email")
    public ResponseEntity<UserResponseDTO> findByEmail(@RequestParam String email) {
        User user = userService.findByEmail(email);
        if (user == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 6. Find user by Full Name (IUserService.findByFullName)
    @GetMapping("/full-name")
    public ResponseEntity<UserResponseDTO> findByFullName(@RequestParam String fullName) {
        User user = userService.findByFullName(fullName);
        if (user == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 7. Find users by Role (IUserService.findByUserRole)
    @GetMapping("/role/{userRole}")
    public ResponseEntity<List<UserResponseDTO>> findByUserRole(@PathVariable Role userRole) {
        List<UserResponseDTO> users = userService.findByUserRole(userRole)
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 8. Find users by Date Created Range (IUserService.findByDateCreated)
    // Example: /api/users/date-range?start=2026-10-01T00:00:00Z&end=2026-10-16T23:59:59Z
    @GetMapping("/date-range")
    public ResponseEntity<List<UserResponseDTO>> findByDateCreated(
            @RequestParam Instant start,
            @RequestParam Instant end) {
        List<UserResponseDTO> users = userService.findByDateCreated(start, end)
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 9. Check if email exists (IUserService.existsByEmail)
    @GetMapping("/exists")
    public ResponseEntity<Map<String, Boolean>> existsByEmail(@RequestParam String email) {
        boolean exists = userService.existsByEmail(email);
        return ResponseEntity.ok(Map.of("exists", exists));
    }

    // 10. Update user details (IService.update)
    @PutMapping("/{id}")
    public ResponseEntity<UserResponseDTO> update(@PathVariable UUID id, @RequestBody User updatedUser) {
        User existingUser = userService.read(id);
        if (existingUser == null) {
            return ResponseEntity.notFound().build();
        }

        existingUser.setFullName(updatedUser.getFullName());
        existingUser.setPhoneNumber(updatedUser.getPhoneNumber());
        existingUser.setEmail(updatedUser.getEmail());
        existingUser.setUserRole(updatedUser.getUserRole());

        User savedUser = userService.update(existingUser);
        return ResponseEntity.ok(UserResponseDTO.fromEntity(savedUser));
    }

    // 11. Update user password by email (IUserService.updatePassword)
    @PatchMapping("/password")
    public ResponseEntity<String> updatePassword(@RequestBody UpdatePasswordRequest request) {
        boolean updated = userService.updatePassword(request.getEmail(), request.getNewPassword());
        if (!updated) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("No user found with email: " + request.getEmail());
        }
        return ResponseEntity.ok("Password updated successfully.");
    }

    // 12. Delete user by ID (IService.delete)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        if (userService.read(id) == null) {
            return ResponseEntity.notFound().build();
        }
        userService.delete(id);
        return ResponseEntity.noContent().build();
    }
}