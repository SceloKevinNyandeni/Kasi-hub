package co.za.kasihub.Controller;

import co.za.kasihub.Domain.User;
import co.za.kasihub.DTO.*;
import co.za.kasihub.Service.*;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final IUserService userService;

    @Autowired
    public UserController(IUserService userService) {
        this.userService = userService;
    }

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
                return ResponseEntity.badRequest().build(); // Validation failed in Factory
            }
            return ResponseEntity.status(HttpStatus.CREATED).body(UserResponseDTO.fromEntity(createdUser));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }
}
