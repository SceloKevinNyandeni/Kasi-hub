package co.za.kasihub.Controller;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Config.ClientIpResolver;
import co.za.kasihub.Config.DemoDataSeeder;
import co.za.kasihub.DTO.DeleteAccountRequest;
import co.za.kasihub.DTO.LoginRequest;
import co.za.kasihub.DTO.RequestRegistration;
import co.za.kasihub.DTO.UpdateProfileRequest;
import co.za.kasihub.DTO.UserResponseDTO;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Service.IUserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private static final int STANDARD_SESSION_SECONDS = 60 * 30; // 30 minutes
    private static final int REMEMBER_ME_SESSION_SECONDS = 60 * 60 * 24 * 30; // 30 days

    private final IUserService userService;
    private final SecurityContextRepository securityContextRepository;
    private final ObjectProvider<ApiRateLimiter> apiRateLimiterProvider;
    private final ObjectProvider<ClientIpResolver> clientIpResolverProvider;
    private final boolean cookieSecure;
    private final String cookieSameSite;
    private final String cookiePath;
    private final String cookieDomain;
    private final boolean demoMode;

    @Autowired
    public UserController(
            IUserService userService,
            SecurityContextRepository securityContextRepository,
            ObjectProvider<ApiRateLimiter> apiRateLimiterProvider,
            ObjectProvider<ClientIpResolver> clientIpResolverProvider,
            @Value("${kasihub.user.session.cookie-secure:false}") boolean cookieSecure,
            @Value("${kasihub.user.session.cookie-same-site:Lax}") String cookieSameSite,
            @Value("${kasihub.user.session.cookie-path:/}") String cookiePath,
            @Value("${kasihub.user.session.cookie-domain:}") String cookieDomain,
            @Value("${kasihub.demo.enabled:false}") boolean demoMode
    ) {
        this.userService = userService;
        this.securityContextRepository = securityContextRepository;
        this.apiRateLimiterProvider = apiRateLimiterProvider;
        this.clientIpResolverProvider = clientIpResolverProvider;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = (cookieSameSite == null || cookieSameSite.isBlank()) ? "Lax" : cookieSameSite.trim();
        this.cookiePath = (cookiePath == null || cookiePath.isBlank()) ? "/" : cookiePath.trim();
        this.cookieDomain = (cookieDomain == null || cookieDomain.isBlank()) ? null : cookieDomain.trim();
        this.demoMode = demoMode;
    }

    private ResponseCookie buildSessionCookie(String value, Duration maxAge) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from("JSESSIONID", value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path(cookiePath)
                .sameSite(cookieSameSite);
        if (cookieDomain != null) {
            builder.domain(cookieDomain);
        }
        if (maxAge != null) {
            builder.maxAge(maxAge);
        }
        return builder.build();
    }

    private void establishSession(
            User user,
            boolean rememberMe,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String roleName = user.getUserRole() != null ? user.getUserRole().name() : Role.USER.name();
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                user.getUserId().toString(),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + roleName))
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        HttpSession session = request.getSession(false);
        if (session != null) {
            // Rotate session identifier on authentication to prevent session fixation
            request.changeSessionId();
            session = request.getSession(false);
        } else {
            session = request.getSession(true);
        }
        session.setMaxInactiveInterval(rememberMe ? REMEMBER_ME_SESSION_SECONDS : STANDARD_SESSION_SECONDS);
        securityContextRepository.saveContext(context, request, response);

        ResponseCookie sessionCookie = buildSessionCookie(
                session.getId(),
                rememberMe ? Duration.ofSeconds(REMEMBER_ME_SESSION_SECONDS) : null
        );
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.toString());
    }

    private String resolveClientIp(HttpServletRequest request) {
        ClientIpResolver resolver = clientIpResolverProvider != null ? clientIpResolverProvider.getIfAvailable() : null;
        return resolver != null ? resolver.resolve(request) : request.getRemoteAddr();
    }

    // 1. Register a new user via Factory + PasswordEncoder and start an authenticated session
    @PostMapping("/register")
    public ResponseEntity<?> registerUser(
            @Valid @RequestBody RequestRegistration request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        if (demoMode) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "status", 403,
                    "error", "Forbidden",
                    "message", "Public registration is disabled in this portfolio demo. Please sign in with one of the demo accounts."
            ));
        }
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkUserRegister(resolveClientIp(httpRequest));
        }
        try {
            User createdUser = userService.registerUser(
                    request.getFullName(),
                    request.getPhoneNumber(),
                    request.getEmail(),
                    request.getPassword(),
                    request.getUserRole()
            );
            if (createdUser == null) {
                return ResponseEntity.badRequest().body("User registration failed validation.");
            }
            establishSession(createdUser, true, httpRequest, httpResponse);
            return ResponseEntity.status(HttpStatus.CREATED).body(UserResponseDTO.fromEntity(createdUser));
        } catch (IllegalArgumentException e) {
            HttpStatus status = e.getMessage() != null && e.getMessage().startsWith("Email already in use")
                    ? HttpStatus.CONFLICT
                    : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status).body(e.getMessage());
        }
    }

    // 1b. Authenticate an existing user and start an authenticated session (supports Remember Me)
    @PostMapping("/login")
    public ResponseEntity<?> loginUser(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        if (request == null || request.getEmail() == null || request.getPassword() == null) {
            return ResponseEntity.badRequest().body("Email and password are required.");
        }
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkUserLogin(request.getEmail(), resolveClientIp(httpRequest));
        }
        User user = userService.authenticate(request.getEmail(), request.getPassword());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid email or password.");
        }
        establishSession(user, request.isRememberMe(), httpRequest, httpResponse);
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 1c. Clear the current authenticated session
    @PostMapping("/logout")
    public ResponseEntity<Void> logoutUser(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        SecurityContextHolder.clearContext();
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        ResponseCookie expired = buildSessionCookie("", Duration.ZERO);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, expired.toString());
        return ResponseEntity.noContent().build();
    }

    // 1d. Return currently authenticated session user (used for session hydration)
    @GetMapping("/me")
    public ResponseEntity<UserResponseDTO> getCurrentUser(Authentication authentication) {
        User user = resolveAuthenticatedUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 1d-b. Update authenticated user's editable profile fields (name and avatar only)
    @PatchMapping("/me/profile")
    public ResponseEntity<?> updateMyProfile(
            @Valid @RequestBody UpdateProfileRequest request,
            Authentication authentication
    ) {
        User user = resolveAuthenticatedUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Authentication is required.");
        }
        if (request == null) {
            return ResponseEntity.badRequest().body("Profile update payload is required.");
        }
        User updated = userService.updateProfile(
                user.getUserId(),
                request.getFullName(),
                request.getAvatarId(),
                request.getAvatarName()
        );
        return ResponseEntity.ok(UserResponseDTO.fromEntity(updated));
    }

    // 1d-c. Self-service account deletion (POPIA right to erasure; requires password confirmation)
    @DeleteMapping("/me")
    public ResponseEntity<?> deleteMyAccount(
            @Valid @RequestBody DeleteAccountRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        User user = resolveAuthenticatedUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Authentication is required.");
        }
        if (demoMode && DemoDataSeeder.isDemoEmail(user.getEmail())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "status", 403,
                    "error", "Forbidden",
                    "message", "Demo accounts cannot be deleted in portfolio demo mode."
            ));
        }
        userService.deleteOwnAccount(user.getUserId(), request.getPassword());

        SecurityContextHolder.clearContext();
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        ResponseCookie expired = buildSessionCookie("", Duration.ZERO);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, expired.toString());
        return ResponseEntity.noContent().build();
    }

    private User resolveAuthenticatedUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || authentication.getName() == null) {
            return null;
        }
        try {
            UUID userId = UUID.fromString(authentication.getName());
            return userService.findById(userId);
        } catch (IllegalArgumentException ex) {
            return userService.findByEmail(authentication.getName());
        }
    }

    // 2. Create user (IService.create)
    @PostMapping
    public ResponseEntity<UserResponseDTO> create(@RequestBody User user) {
        User createdUser = userService.create(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponseDTO.fromEntity(createdUser));
    }

    // 3. Get all users (IUserService.getAll)
    @GetMapping
    public ResponseEntity<List<UserResponseDTO>> getAll() {
        List<UserResponseDTO> users = userService.getAll()
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 4. Get user by ID (IService.read / IUserService.findById)
    @GetMapping("/{id}")
    public ResponseEntity<UserResponseDTO> getById(@PathVariable UUID id) {
        User user = userService.findById(id);
        if (user == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(UserResponseDTO.fromEntity(user));
    }

    // 5. Find users by Role (IUserService.findByUserRole - restricted at SecurityConfig)
    @GetMapping("/role/{userRole}")
    public ResponseEntity<List<UserResponseDTO>> findByUserRole(@PathVariable Role userRole) {
        List<UserResponseDTO> users = userService.findByUserRole(userRole)
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 8. Find users by Date Created Range (IUserService.findByDateCreated)
    // Example: /api/users/date-range?start=2026-10-01T00:00:00Z&end=2026-10-16T23:59:59Z
    @GetMapping("/date-range")
    public ResponseEntity<List<UserResponseDTO>> findByDateCreated(
            @RequestParam Instant start,
            @RequestParam Instant end) {
        List<UserResponseDTO> users = userService.findByDateCreated(start, end)
                .stream()
                .map(UserResponseDTO::fromEntity)
                .toList();
        return ResponseEntity.ok(users);
    }

    // 7. Update user details (IService.update - restricted at SecurityConfig)
    @PutMapping("/{id}")
    public ResponseEntity<UserResponseDTO> update(@PathVariable UUID id, @RequestBody User updatedUser) {
        User existingUser = userService.read(id);
        if (existingUser == null) {
            return ResponseEntity.notFound().build();
        }
        if (demoMode && DemoDataSeeder.isDemoEmail(existingUser.getEmail())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        existingUser.setFullName(updatedUser.getFullName());
        existingUser.setPhoneNumber(updatedUser.getPhoneNumber());
        existingUser.setEmail(updatedUser.getEmail());
        if (updatedUser.getUserRole() != null && updatedUser.getUserRole() != Role.ADMIN) {
            existingUser.setUserRole(updatedUser.getUserRole());
        }

        User savedUser = userService.update(existingUser);
        return ResponseEntity.ok(UserResponseDTO.fromEntity(savedUser));
    }

    // 11. Delete user by ID (IService.delete)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        User existingUser = userService.read(id);
        if (existingUser == null) {
            return ResponseEntity.notFound().build();
        }
        if (demoMode && DemoDataSeeder.isDemoEmail(existingUser.getEmail())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        userService.delete(id);
        return ResponseEntity.noContent().build();
    }
}