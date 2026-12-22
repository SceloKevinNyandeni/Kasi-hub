package co.za.kasihub.admin.dto;

import co.za.kasihub.admin.AdminAccount;
import co.za.kasihub.admin.AdminLevel;
import co.za.kasihub.admin.AdminPermission;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminProfileDto(
        UUID id,
        String fullName,
        String email,
        AdminLevel adminLevel,
        List<String> permissions,
        boolean active,
        Instant lastLoginAt,
        Instant createdAt,
        Instant sessionExpiresAt
) {
    public static AdminProfileDto fromEntity(AdminAccount account, Instant sessionExpiresAt) {
        List<String> perms = account.getAdminLevel().getPermissions().stream()
                .map(AdminPermission::name)
                .sorted()
                .toList();
        return new AdminProfileDto(
                account.getId(),
                account.getFullName(),
                account.getEmail(),
                account.getAdminLevel(),
                perms,
                account.isActive(),
                account.getLastLoginAt(),
                account.getCreatedAt(),
                sessionExpiresAt
        );
    }
}
