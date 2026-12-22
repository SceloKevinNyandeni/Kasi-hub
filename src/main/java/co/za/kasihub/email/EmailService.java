package co.za.kasihub.email;

public interface EmailService {

    /**
     * Sends an HTML password-reset verification code email to the user.
     */
    void sendPasswordResetCode(
            String recipientEmail,
            String recipientName,
            String verificationCode,
            long expiryMinutes
    );

    /**
     * Sends an HTML confirmation email after a password change completes.
     */
    void sendPasswordChangedConfirmation(
            String recipientEmail,
            String recipientName
    );
}
