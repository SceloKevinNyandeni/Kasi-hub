package co.za.kasihub.Factory;
import co.za.kasihub.Domain.*;
import java.time.Instant;

public class UserFactory {

    public static User createUser(String fullName, String phoneNumber, String email, String hashedPassword, Role userRole) {
        User user = new User();
        user.setFullName(fullName);
        user.setPhoneNumber(phoneNumber);
        user.setEmail(email);
        user.setHashedPassword(hashedPassword);
        user.setUserRole(userRole);
        user.setCreatedAt(Instant.now());
        return user;
    }
}
