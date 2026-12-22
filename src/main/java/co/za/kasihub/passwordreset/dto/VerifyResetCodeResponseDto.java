package co.za.kasihub.passwordreset.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class VerifyResetCodeResponseDto {
    private String message;
    private String resetToken;
    private long expiresInSeconds;
}
