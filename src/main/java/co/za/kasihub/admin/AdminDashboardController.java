package co.za.kasihub.admin;

import co.za.kasihub.admin.dto.AdminDashboardOverviewDto;
import co.za.kasihub.admin.dto.AdminProfileDto;
import co.za.kasihub.admin.dto.CreateAdminAccountRequestDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminDashboardController {

    private final AdminDashboardService adminDashboardService;
    private final AdminAuthService adminAuthService;

    public AdminDashboardController(
            AdminDashboardService adminDashboardService,
            AdminAuthService adminAuthService
    ) {
        this.adminDashboardService = adminDashboardService;
        this.adminAuthService = adminAuthService;
    }

    @GetMapping("/dashboard/overview")
    @PreAuthorize("hasAuthority('PERM_DASHBOARD_VIEW')")
    public ResponseEntity<AdminDashboardOverviewDto> getDashboardOverview() {
        return ResponseEntity.ok(adminDashboardService.getOverview());
    }

    @GetMapping("/accounts")
    @PreAuthorize("hasAuthority('PERM_ADMIN_ACCOUNTS_MANAGE')")
    public ResponseEntity<List<AdminProfileDto>> listAdminAccounts() {
        return ResponseEntity.ok(adminAuthService.listAdminAccounts());
    }

    @PostMapping("/accounts")
    @PreAuthorize("hasAuthority('PERM_ADMIN_ACCOUNTS_MANAGE')")
    public ResponseEntity<AdminProfileDto> provisionAdminAccount(
            @Valid @RequestBody CreateAdminAccountRequestDto request
    ) {
        AdminProfileDto created = adminAuthService.provisionAdmin(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
