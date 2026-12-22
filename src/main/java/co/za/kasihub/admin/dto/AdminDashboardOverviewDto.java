package co.za.kasihub.admin.dto;

import java.time.Instant;
import java.util.List;

public record AdminDashboardOverviewDto(
        long totalUsers,
        long residentUsers,
        long serviceProviders,
        long totalListings,
        long activeListings,
        long inactiveListings,
        long activeAdministrators,
        List<CategoryCountDto> listingsByCategory,
        Instant generatedAt
) {
}
