package co.za.kasihub.DTO;

import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class UserResponseDTO {
    private UUID userId;
    private String fullName;
    private String email;
    private String phoneNumber;
    private Role userRole;
    private String avatarId;
    private String avatarName;
    private Instant createdAt;

    public static UserResponseDTO fromEntity(User user) {
        return UserResponseDTO.builder()
                .userId(user.getUserId())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .phoneNumber(user.getPhoneNumber())
                .userRole(user.getUserRole())
                .avatarId(user.getAvatarId())
                .avatarName(user.getAvatarName())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
