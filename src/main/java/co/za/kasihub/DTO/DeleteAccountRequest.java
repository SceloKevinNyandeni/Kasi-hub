package co.za.kasihub.DTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DeleteAccountRequest {

    @NotBlank(message = "Current password is required to confirm account deletion.")
    @Size(max = 128, message = "Password must not exceed 128 characters.")
    private String password;
}
