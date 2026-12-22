package co.za.kasihub.Service;

import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Component
public class WhatsAppUrlBuilder {

    private static final String WA_ME_BASE_URL = "https://wa.me/";
    private static final String DEFAULT_COUNTRY_CODE = "27";

    public String buildDeepLink(String whatsappNumber, String listingTitle) {
        String sanitized = sanitizePhoneNumber(whatsappNumber);
        String message = (listingTitle != null && !listingTitle.isBlank())
                ? "Hi I saw your listing \"" + listingTitle.trim() + "\" on Kasi Hub"
                : "Hi I saw your listing on Kasi Hub";
        String encodedMessage = URLEncoder.encode(message, StandardCharsets.UTF_8);
        return WA_ME_BASE_URL + sanitized + "?text=" + encodedMessage;
    }

    public String sanitizePhoneNumber(String rawNumber) {
        if (rawNumber == null || rawNumber.isBlank()) {
            throw new IllegalArgumentException("WhatsApp number must not be blank");
        }

        String digits = rawNumber.replaceAll("[^0-9]", "");

        // Normalize South African 10-digit local mobile/landline format (e.g. 0821234567 -> 27821234567)
        if (digits.startsWith("0") && digits.length() == 10) {
            digits = DEFAULT_COUNTRY_CODE + digits.substring(1);
        }

        if (digits.length() < 7 || digits.length() > 15) {
            throw new IllegalArgumentException("WhatsApp number must contain between 7 and 15 digits");
        }

        return digits;
    }
}
