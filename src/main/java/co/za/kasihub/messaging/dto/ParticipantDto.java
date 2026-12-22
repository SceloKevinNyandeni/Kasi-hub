package co.za.kasihub.messaging.dto;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

/**
 * Privacy-safe participant summary. Never exposes email addresses or telephone numbers.
 */
@Getter
@Builder
public class ParticipantDto {
    private UUID userId;
    private String fullName;
    private String avatarId;
    private String avatarName;
    private Role role;

    public static ParticipantDto fromUser(User user) {
        if (user == null) return null;
        return ParticipantDto.builder()
                .userId(user.getUserId())
                .fullName(user.getFullName())
                .avatarId(user.getAvatarId())
                .avatarName(user.getAvatarName())
                .role(user.getUserRole())
                .build();
    }
}
