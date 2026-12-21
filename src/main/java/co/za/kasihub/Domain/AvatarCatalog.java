package co.za.kasihub.Domain;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict allowlist of supported Kasi Hub avatar identifiers (6 Male, 6 Female, 6 Animal)
 * and validation rules for user-defined avatar names (single word, ASCII letters/numbers/characters,
 * no spaces, no emojis).
 */
public final class AvatarCatalog {

    public static final String AVATAR_ID_REGEX = "^(male|female|animal)-[1-6]$";

    /**
     * Strictly one word (1-30 chars) using printable non-whitespace ASCII characters only
     * (letters, numbers, and standard characters). Rejects all spaces and Unicode emojis.
     */
    public static final int MAX_AVATAR_NAME_LENGTH = 30;
    public static final String AVATAR_NAME_REGEX = "^[!-~]{1,30}$";
    public static final String OPTIONAL_AVATAR_NAME_REGEX = "^$|^[!-~]{1,30}$";
    private static final Pattern AVATAR_NAME_PATTERN = Pattern.compile(AVATAR_NAME_REGEX);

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

    /**
     * Validates a user-provided custom avatar name. Null or empty string means unnamed (allowed).
     * Any whitespace (leading, trailing, or internal) or non-ASCII characters (including emojis) are rejected.
     */
    public static boolean isValidAvatarName(String avatarName) {
        if (avatarName == null || avatarName.isEmpty()) {
            return true;
        }
        return AVATAR_NAME_PATTERN.matcher(avatarName).matches();
    }

    public static String normalizeAvatarName(String avatarName) {
        if (avatarName == null || avatarName.isEmpty()) {
            return null;
        }
        return avatarName;
    }
}
