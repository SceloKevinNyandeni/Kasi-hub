package co.za.kasihub.admin.dto;

import co.za.kasihub.admin.AdminLevel;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateAdminAccountRequestDto(
        @NotBlank(message = "Full name is required.")
        @Size(min = 2, max = 100, message = "Full name must be between 2 and 100 characters.")
        String fullName,

        @NotBlank(message = "Email address is required.")
        @Email(message = "Enter a valid email address.")
        @Size(max = 150, message = "Email must not exceed 150 characters.")
        String email,

        @NotBlank(message = "Password is required.")
        @Size(min = 12, max = 128, message = "Administrator password must be at least 12 characters long.")
        String password,

        @NotNull(message = "Admin level is required.")
        AdminLevel adminLevel
) {
}
