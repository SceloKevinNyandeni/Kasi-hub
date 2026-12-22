package co.za.kasihub.admin;

/**
 * Fine-grained administrative permissions mapped from {@link AdminLevel}.
 * Designed so future admin modules can enforce granular authorization checks.
 */
public enum AdminPermission {
    DASHBOARD_VIEW,
    ADMIN_ACCOUNTS_MANAGE,
    USERS_VIEW,
    LISTINGS_MODERATE,
    AUDIT_VIEW
}
