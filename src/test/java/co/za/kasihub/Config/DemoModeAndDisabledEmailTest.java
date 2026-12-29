package co.za.kasihub.Config;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.SavedListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.email.DisabledEmailServiceImpl;
import co.za.kasihub.email.EmailService;
import co.za.kasihub.messaging.Conversation;
import co.za.kasihub.messaging.ConversationRepository;
import co.za.kasihub.messaging.Message;
import co.za.kasihub.messaging.MessageRepository;
import co.za.kasihub.passwordreset.PasswordResetRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the Render Free portfolio demo mode under active {@code render} profile:
 * - GET /api/public/capabilities exposes demoMode=true, registrationEnabled=false, emailEnabled=false,
 *   and both non-admin demo accounts with passwords (demo mode only).
 * - Public registration is disabled (HTTP 403).
 * - Password changes and account deletion on demo accounts are blocked (HTTP 403).
 * - Failed logins from one visitor IP cannot lock other visitors out of shared demo accounts.
 * - Restarting DemoDataSeeder restores mutated demo data without touching non-demo rows.
 * - ClientIpResolver resists spoofed X-Forwarded-For headers under render profile.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("render")
@TestPropertySource(properties = {
        "DB_URL=jdbc:h2:mem:render_demo_test_db;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "DB_USERNAME=sa",
        "DB_PASSWORD=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "CORS_ALLOWED_ORIGINS=https://kasi-hub.pages.dev",
        "EMAIL_PROVIDER=disabled",
        "DEMO_MODE_ENABLED=true",
        "PROXY_SHARED_SECRET=test-proxy-secret"
})
class DemoModeAndDisabledEmailTest {

    // Bypass PostgreSQL TLS check in RenderConfigValidator so we can boot real render beans against H2
    @MockitoBean
    private RenderConfigValidator renderConfigValidator;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmailService emailService;

    @Autowired
    private DemoDataSeeder demoDataSeeder;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ListingRepository listingRepository;

    @Autowired
    private SavedListingRepository savedListingRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private PasswordResetRepository passwordResetRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @BeforeEach
    void setUp() {
        apiRateLimiter.clearAll();
        demoDataSeeder.run(new DefaultApplicationArguments());
    }

    @AfterEach
    void tearDown() {
        apiRateLimiter.clearAll();
        passwordResetRepository.deleteAll();
        messageRepository.deleteAll();
        conversationRepository.deleteAll();
        savedListingRepository.deleteAll();
        listingRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void demoMode_exposesDemoCredentialsDisablesRegistrationAndBlocksDemoAccountMutations() throws Exception {
        assertThat(emailService).isInstanceOf(DisabledEmailServiceImpl.class);

        mockMvc.perform(get("/api/public/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoMode").value(true))
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.registrationEnabled").value(false))
                .andExpect(jsonPath("$.demoAccounts.length()").value(2))
                .andExpect(jsonPath("$.demoAccounts[0].email").value(DemoDataSeeder.DEMO_CUSTOMER_EMAIL))
                .andExpect(jsonPath("$.demoAccounts[0].password").value("DemoCustomer#2026"))
                .andExpect(jsonPath("$.demoAccounts[1].email").value(DemoDataSeeder.DEMO_PROVIDER_EMAIL))
                .andExpect(jsonPath("$.demoAccounts[1].password").value("DemoProvider#2026"));

        MvcResult csrfRes = mockMvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        Cookie xsrf = csrfRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();

        // 1. Public registration must be disabled (403)
        mockMvc.perform(post("/api/users/register")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Blocked Visitor",
                                  "phoneNumber": "0721112222",
                                  "email": "visitor@example.com",
                                  "password": "StrongPassword123!",
                                  "userRole": "USER"
                                }
                                """))
                .andExpect(status().isForbidden());

        // 2. Password reset endpoints must reject demo accounts (403) with zero persisted OTP rows
        MvcResult forgotRes = mockMvc.perform(post("/api/auth/forgot-password")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\"}"))
                .andExpect(status().isForbidden())
                .andReturn();
        assertThat(forgotRes.getResponse().getContentAsString()).doesNotMatch(".*\\b\\d{6}\\b.*");
        assertThat(passwordResetRepository.count()).isZero();

        mockMvc.perform(post("/api/auth/verify-reset-code")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\",\"code\":\"123456\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/reset-password")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resetToken\":\"fake-token\",\"newPassword\":\"NewPass123!\",\"confirmPassword\":\"NewPass123!\"}"))
                .andExpect(status().isForbidden());

        // 3. Log in as Demo Customer and verify self-service account deletion is blocked (403)
        MvcResult loginRes = mockMvc.perform(post("/api/users/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\",\"password\":\"DemoCustomer#2026\",\"rememberMe\":false}"))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginRes.getRequest().getSession(false);
        assertThat(session).isNotNull();

        mockMvc.perform(delete("/api/users/me")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"DemoCustomer#2026\"}"))
                .andExpect(status().isForbidden());

        assertThat(userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_CUSTOMER_EMAIL)).isPresent();
    }

    @Test
    void demoMode_failedLoginsFromOneVisitorDoNotLockOutOtherVisitorsFromDemoAccounts() throws Exception {
        MvcResult csrfRes = mockMvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        Cookie xsrf = csrfRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).isNotNull();

        // Visitor A fails MAX_USER_LOGIN_PER_IP times against Demo Customer and gets 429 on their own IP
        for (int i = 0; i < ApiRateLimiter.MAX_USER_LOGIN_PER_IP; i++) {
            mockMvc.perform(post("/api/users/login")
                            .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                            .header("X-XSRF-TOKEN", xsrf.getValue())
                            .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.10")
                            .header("X-Forwarded-For", "203.0.113." + (i + 1))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\",\"password\":\"WrongPass!\",\"rememberMe\":false}"))
                    .andExpect(status().isUnauthorized());
        }

        // Visitor A is now rate-limited on their IP (even while spoofing X-Forwarded-For)
        mockMvc.perform(post("/api/users/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.10")
                        .header("X-Forwarded-For", "203.0.113.250")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\",\"password\":\"DemoCustomer#2026\",\"rememberMe\":false}"))
                .andExpect(status().isTooManyRequests());

        // Visitor B from a different IP MUST still be able to log into the same demo account!
        mockMvc.perform(post("/api/users/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf.getValue()))
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .header(ClientIpResolver.HEADER_TRUE_CLIENT_IP, "198.51.100.20")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoDataSeeder.DEMO_CUSTOMER_EMAIL + "\",\"password\":\"DemoCustomer#2026\",\"rememberMe\":false}"))
                .andExpect(status().isOk());
    }

    @Test
    void demoSeederRestart_restoresMutatedDemoDataWithoutTouchingNonDemoRows() {
        GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

        // 1. Insert a non-demo user + non-demo listing that must NEVER be touched
        User realUser = new User();
        realUser.setEmail("real.owner@example.com");
        realUser.setFullName("Real Non-Demo Owner");
        realUser.setPhoneNumber("0791234567");
        realUser.setUserRole(Role.SERVICE_PROVIDER);
        realUser.setHashedPassword(passwordEncoder.encode("RealSecret#2026"));
        realUser.setCreatedAt(Instant.now());
        realUser = userRepository.save(realUser);

        Listing realListing = new Listing();
        realListing.setProvider(realUser);
        realListing.setCategory(Category.DAYCARE);
        realListing.setTitle("Non-Demo Community Creche");
        realListing.setDescription("Must survive demo restart reset untouched.");
        realListing.setPriceCents(90000L);
        realListing.setWhatsappNumber("+27791234567");
        Point pt = gf.createPoint(new Coordinate(27.92, -26.24));
        pt.setSRID(4326);
        realListing.setLocation(pt);
        realListing.setAddressText("Soweto");
        realListing.setActive(true);
        realListing = listingRepository.save(realListing);

        // 2. Mutate demo user profile, deactivate a demo listing, add an extra visitor listing,
        //    delete demo saved listings, and append an extra chat message
        User demoCustomer = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_CUSTOMER_EMAIL).orElseThrow();
        demoCustomer.setFullName("Vandalized Demo Name");
        demoCustomer.setAvatarName("Vandal");
        userRepository.save(demoCustomer);

        User demoProvider = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_PROVIDER_EMAIL).orElseThrow();
        List<Listing> demoListings = listingRepository.findByProviderId(demoProvider.getUserId());
        Listing firstDemo = demoListings.getFirst();
        firstDemo.setActive(false);
        firstDemo.setPriceCents(999999L);
        listingRepository.save(firstDemo);

        Listing extraVisitorListing = new Listing();
        extraVisitorListing.setProvider(demoProvider);
        extraVisitorListing.setCategory(Category.BACKROOM);
        extraVisitorListing.setTitle("Visitor Junk Listing");
        extraVisitorListing.setDescription("Should be cleaned on restart.");
        extraVisitorListing.setPriceCents(100L);
        extraVisitorListing.setWhatsappNumber("+2771000002");
        extraVisitorListing.setLocation(pt);
        extraVisitorListing.setActive(true);
        listingRepository.save(extraVisitorListing);

        savedListingRepository.deleteAll();

        Conversation demoConv = conversationRepository.findAllForUser(demoCustomer.getUserId()).getFirst();
        Message junkMsg = new Message();
        junkMsg.setConversation(demoConv);
        junkMsg.setSender(demoCustomer);
        junkMsg.setContent("Junk visitor message that should reset on restart");
        messageRepository.save(junkMsg);

        // 3. Simulate Render container restart
        demoDataSeeder.run(new DefaultApplicationArguments());

        // 4. Verify demo data was cleanly restored
        User restoredCustomer = userRepository.findByEmailIgnoreCase(DemoDataSeeder.DEMO_CUSTOMER_EMAIL).orElseThrow();
        assertThat(restoredCustomer.getFullName()).isEqualTo("Thabo Dlamini (Demo)");
        assertThat(restoredCustomer.getAvatarName()).isNull();

        List<Listing> restoredDemoListings = listingRepository.findByProviderId(demoProvider.getUserId());
        assertThat(restoredDemoListings).hasSize(4);
        assertThat(restoredDemoListings).allSatisfy(l -> assertThat(l.isActive()).isTrue());
        assertThat(restoredDemoListings).noneMatch(l -> "Visitor Junk Listing".equals(l.getTitle()));

        assertThat(savedListingRepository.findActiveSavedListingIdsByUserId(demoCustomer.getUserId())).hasSize(1);
        assertThat(messageRepository.count()).isEqualTo(2);

        // 5. Verify non-demo user & non-demo listing were 100% untouched
        User preservedUser = userRepository.findByEmailIgnoreCase("real.owner@example.com").orElseThrow();
        assertThat(preservedUser.getFullName()).isEqualTo("Real Non-Demo Owner");
        assertThat(listingRepository.findById(realListing.getId())).isPresent();
        assertThat(listingRepository.findById(realListing.getId()).orElseThrow().getTitle())
                .isEqualTo("Non-Demo Community Creche");
    }
}
