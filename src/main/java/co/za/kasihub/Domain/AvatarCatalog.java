package co.za.kasihub.Domain;

import java.util.Locale;
import java.util.Set;

/**
 * Strict allowlist of supported Kasi Hub avatar identifiers (6 Male, 6 Female, 6 Animal).
 * Enforced in both request DTO validation and UserService without requiring a database enum migration.
 */
public final class AvatarCatalog {

    public static final String AVATAR_ID_REGEX = "^(male|female|animal)-[1-6]$";

    public static final Set<String> VALID_AVATAR_IDS = Set.of(
            "male-1", "male-2", "male-3", "male-4", "male-5", "male-6",
            "female-1", "female-2", "female-3", "female-4", "female-5", "female-6",
            "animal-1", "animal-2", "animal-3", "animal-4", "animal-5", "animal-6"
    );

    private AvatarCatalog() {
    }

    public static String normalize(String avatarId) {
        if (avatarId == null || avatarId.isBlank()) {
            return null;
        }
        return avatarId.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValid(String avatarId) {
        String normalized = normalize(avatarId);
        return normalized == null || VALID_AVATAR_IDS.contains(normalized);
    }
}
