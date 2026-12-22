package co.za.kasihub.admin;

import java.util.EnumSet;
import java.util.Set;

/**
 * Tiered administrative permission levels to support multi-role administration
 * without mixing administrator privileges into regular user roles.
 */
public enum AdminLevel {
    SUPER_ADMIN(EnumSet.allOf(AdminPermission.class)),
    PLATFORM_ADMIN(EnumSet.of(
            AdminPermission.DASHBOARD_VIEW,
            AdminPermission.USERS_VIEW,
            AdminPermission.LISTINGS_MODERATE,
            AdminPermission.AUDIT_VIEW
    )),
    MODERATOR(EnumSet.of(
            AdminPermission.DASHBOARD_VIEW,
            AdminPermission.LISTINGS_MODERATE
    )),
    SUPPORT_ADMIN(EnumSet.of(
            AdminPermission.DASHBOARD_VIEW,
            AdminPermission.USERS_VIEW
    ));

    private final Set<AdminPermission> permissions;

    AdminLevel(Set<AdminPermission> permissions) {
        this.permissions = Set.copyOf(permissions);
    }

    public Set<AdminPermission> getPermissions() {
        return permissions;
    }
}
