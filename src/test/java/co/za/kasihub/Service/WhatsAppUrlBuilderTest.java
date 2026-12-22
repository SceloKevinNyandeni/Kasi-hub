package co.za.kasihub.Service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WhatsAppUrlBuilderTest {

    private final WhatsAppUrlBuilder builder = new WhatsAppUrlBuilder();

    @Test
    void sanitizePhoneNumber_normalizesSouthAfricanLocalNumber() {
        assertThat(builder.sanitizePhoneNumber("082 123 4567")).isEqualTo("27821234567");
        assertThat(builder.sanitizePhoneNumber("082-123-4567")).isEqualTo("27821234567");
    }

    @Test
    void sanitizePhoneNumber_preservesInternationalDigits() {
        assertThat(builder.sanitizePhoneNumber("+27 82 123 4567")).isEqualTo("27821234567");
        assertThat(builder.sanitizePhoneNumber("27821234567")).isEqualTo("27821234567");
    }

    @Test
    void sanitizePhoneNumber_rejectsBlankOrInvalidLength() {
        assertThatThrownBy(() -> builder.sanitizePhoneNumber("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.sanitizePhoneNumber("12345"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.sanitizePhoneNumber("1234567890123456"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void buildDeepLink_encodesListingTitleIntoWaMeUrl() {
        String url = builder.buildDeepLink("+27 82 555 0199", "Soweto School Shuttle");

        assertThat(url).startsWith("https://wa.me/27825550199?text=");
        assertThat(url).contains("Soweto+School+Shuttle");
        assertThat(url).contains("Kasi+Hub");
    }

    @Test
    void buildDeepLink_usesFallbackMessageWhenTitleBlank() {
        String url = builder.buildDeepLink("0825550199", "  ");

        assertThat(url).isEqualTo("https://wa.me/27825550199?text=Hi+I+saw+your+listing+on+Kasi+Hub");
    }
}
