package co.za.kasihub.DTO;

import co.za.kasihub.Domain.AvatarCatalog;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateProfileRequest {

    @NotBlank(message = "Full name is required.")
    @Size(min = 2, max = 100, message = "Full name must be between 2 and 100 characters.")
    private String fullName;

    @Pattern(regexp = AvatarCatalog.AVATAR_ID_REGEX, message = "Invalid avatar selection.")
    private String avatarId;

    @Pattern(
            regexp = AvatarCatalog.OPTIONAL_AVATAR_NAME_REGEX,
            message = "Avatar name must be one word (1-30 letters, numbers, or standard characters) with no spaces or emojis."
    )
    private String avatarName;
}
