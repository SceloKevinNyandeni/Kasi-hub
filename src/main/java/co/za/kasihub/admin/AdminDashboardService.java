package co.za.kasihub.admin;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.admin.dto.AdminDashboardOverviewDto;
import co.za.kasihub.admin.dto.CategoryCountDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Provides real, database-backed platform overview metrics for the Admin Portal dashboard.
 */
@Service
public class AdminDashboardService {

    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final AdminAccountRepository adminAccountRepository;

    public AdminDashboardService(
            UserRepository userRepository,
            ListingRepository listingRepository,
            AdminAccountRepository adminAccountRepository
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.adminAccountRepository = adminAccountRepository;
    }

    @Transactional(readOnly = true)
    public AdminDashboardOverviewDto getOverview() {
        long totalUsers = userRepository.count();
        long residentUsers = userRepository.countByUserRole(Role.USER);
        long serviceProviders = userRepository.countByUserRole(Role.SERVICE_PROVIDER);

        long totalListings = listingRepository.count();
        long activeListings = listingRepository.countByIsActiveTrue();
        long inactiveListings = listingRepository.countByIsActiveFalse();

        long activeAdmins = adminAccountRepository.countByActiveTrue();

        Map<Category, Long> categoryCounts = new EnumMap<>(Category.class);
        List<Object[]> grouped = listingRepository.countActiveGroupedByCategory();
        if (grouped != null) {
            for (Object[] row : grouped) {
                if (row != null && row.length >= 2 && row[0] instanceof Category cat && row[1] instanceof Number num) {
                    categoryCounts.put(cat, num.longValue());
                }
            }
        }

        List<CategoryCountDto> listingsByCategory = Arrays.stream(Category.values())
                .map(category -> new CategoryCountDto(
                        category.name(),
                        category.getDisplayName(),
                        categoryCounts.getOrDefault(category, 0L)
                ))
                .toList();

        return new AdminDashboardOverviewDto(
                totalUsers,
                residentUsers,
                serviceProviders,
                totalListings,
                activeListings,
                inactiveListings,
                activeAdmins,
                listingsByCategory,
                Instant.now()
        );
    }
}
