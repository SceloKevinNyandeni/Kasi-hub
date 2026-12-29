package co.za.kasihub.Config;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.SavedListing;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.SavedListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.messaging.Conversation;
import co.za.kasihub.messaging.ConversationRepository;
import co.za.kasihub.messaging.ConversationStatus;
import co.za.kasihub.messaging.Message;
import co.za.kasihub.messaging.MessageRepository;
import jakarta.persistence.EntityManager;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Render-only portfolio demo data seeder & restart-restorer.
 * Strictly gated by BOTH {@code @Profile("render")} AND {@code kasihub.demo.enabled=true}.
 * Never runs in local dev, staging, or Google Cloud Run production ({@code prod}).
 *
 * On every container startup/restart, restores strictly the two non-admin demo accounts
 * (Customer + Service Provider), their 4 canonical Soweto demo listings, the demo customer's
 * saved listing, and the demo-to-demo sample conversation — WITHOUT touching any non-demo
 * users, non-demo listings, non-demo saved listings, or non-demo conversations.
 */
@Component
@Profile("render")
@ConditionalOnProperty(name = "kasihub.demo.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public static final String DEMO_CUSTOMER_EMAIL = "thabo.demo@kasihub.demo";
    public static final String DEMO_PROVIDER_EMAIL = "naledi.demo@kasihub.demo";

    private static final Set<String> DEMO_EMAILS = Set.of(DEMO_CUSTOMER_EMAIL, DEMO_PROVIDER_EMAIL);

    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    private record DemoListingSpec(
            Category category,
            String title,
            String description,
            long priceCents,
            String whatsappNumber,
            double longitude,
            double latitude,
            String addressText,
            int capacity
    ) {}

    private static final List<DemoListingSpec> CANONICAL_DEMO_LISTINGS = List.of(
            new DemoListingSpec(
                    Category.SCHOOL_TRANSPORT,
                    "Orlando West Morning School Run (Demo)",
                    "Safe daily scholar transport covering Orlando West, Diepkloof, and Meadowlands with punctual morning pickup and afternoon drop-off.",
                    65000L,
                    "+2771000002",
                    27.9114, -26.2371,
                    "Vilakazi St, Orlando West, Soweto",
                    12
            ),
            new DemoListingSpec(
                    Category.WORK_TRANSPORT,
                    "Soweto to Sandton Daily Commuter Lift (Demo)",
                    "Reliable weekday lift club departing Protea Glen at 06:15 towards Rosebank and Sandton CBD.",
                    120000L,
                    "+2771000002",
                    27.8321, -26.2779,
                    "Protea Glen, Soweto",
                    6
            ),
            new DemoListingSpec(
                    Category.BACKROOM,
                    "Neat En-Suite Garden Cottage Near Bara (Demo)",
                    "Tiled studio room with private shower, prepaid electricity, secure lockable gate, and walking distance to Chris Hani Baragwanath taxi rank.",
                    260000L,
                    "+2771000002",
                    27.9432, -26.2598,
                    "Diepkloof Zone 3, Soweto",
                    2
            ),
            new DemoListingSpec(
                    Category.DRIVING_SCHOOL,
                    "K53 Code 8 Driving Lessons — Soweto (Demo)",
                    "Patient K53 yard and road lessons with dual-control hatchback, flexible weekend slots, and test-booking guidance.",
                    22000L,
                    "+2771000002",
                    27.8745, -26.2520,
                    "Maponya Mall Area, Pimville, Soweto",
                    1
            )
    );

    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final SavedListingRepository savedListingRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final EntityManager entityManager;
    private final PasswordEncoder passwordEncoder;
    private final String customerPassword;
    private final String providerPassword;

    public DemoDataSeeder(
            UserRepository userRepository,
            ListingRepository listingRepository,
            SavedListingRepository savedListingRepository,
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            EntityManager entityManager,
            PasswordEncoder passwordEncoder,
            @Value("${kasihub.demo.customer-password:DemoCustomer#2026}") String customerPassword,
            @Value("${kasihub.demo.provider-password:DemoProvider#2026}") String providerPassword
    ) {
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.savedListingRepository = savedListingRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.entityManager = entityManager;
        this.passwordEncoder = passwordEncoder;
        this.customerPassword = customerPassword;
        this.providerPassword = providerPassword;
    }

    public static boolean isDemoEmail(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        return DEMO_EMAILS.contains(email.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // 1. Restore canonical non-admin demo accounts without touching any non-demo users
        User customer = restoreDemoUser(
                DEMO_CUSTOMER_EMAIL,
                "Thabo Dlamini (Demo)",
                "0710000001",
                Role.USER,
                "male-1",
                customerPassword
        );
        User provider = restoreDemoUser(
                DEMO_PROVIDER_EMAIL,
                "Naledi Mokoena (Demo)",
                "0710000002",
                Role.SERVICE_PROVIDER,
                "female-1",
                providerPassword
        );

        List<UUID> demoUserIds = List.of(customer.getUserId(), provider.getUserId());

        // 2. Remove ONLY demo-user saved listings (never touches non-demo users' saved listings)
        savedListingRepository.deleteAllByUserUserId(customer.getUserId());
        savedListingRepository.deleteAllByUserUserId(provider.getUserId());

        // 3. Remove ONLY demo-to-demo conversations and their messages/receipts
        //    (never touches conversations involving any non-demo user)
        List<UUID> demoConversationIds = entityManager.createQuery(
                        """
                        SELECT c.id FROM Conversation c
                        WHERE c.customer.userId IN :demoIds
                          AND c.serviceProvider.userId IN :demoIds
                        """,
                        UUID.class
                )
                .setParameter("demoIds", demoUserIds)
                .getResultList();

        if (!demoConversationIds.isEmpty()) {
            entityManager.createQuery(
                            "DELETE FROM MessageReceipt r WHERE r.message.conversation.id IN :convIds")
                    .setParameter("convIds", demoConversationIds)
                    .executeUpdate();
            entityManager.createQuery(
                            "DELETE FROM Message m WHERE m.conversation.id IN :convIds")
                    .setParameter("convIds", demoConversationIds)
                    .executeUpdate();
            entityManager.createQuery(
                            "DELETE FROM Conversation c WHERE c.id IN :convIds")
                    .setParameter("convIds", demoConversationIds)
                    .executeUpdate();
        }
        entityManager.flush();

        // 4. Restore the 4 canonical listings owned by demo provider and clean up extra demo-only listings
        List<Listing> existingProviderListings = listingRepository.findByProviderId(provider.getUserId());
        Map<String, Listing> existingByTitle = new HashMap<>();
        for (Listing existing : existingProviderListings) {
            existingByTitle.putIfAbsent(existing.getTitle(), existing);
        }

        Listing primaryListing = null;
        for (DemoListingSpec spec : CANONICAL_DEMO_LISTINGS) {
            Listing listing = existingByTitle.remove(spec.title());
            if (listing == null) {
                listing = new Listing();
                listing.setProvider(provider);
            }
            applySpec(listing, spec);
            listing = listingRepository.save(listing);
            if (primaryListing == null) {
                primaryListing = listing;
            }
        }

        // Delete any visitor-created extra listings owned by demo provider, ONLY if no non-demo rows reference them
        for (Listing extra : existingByTitle.values()) {
            long nonDemoRefs = countNonDemoListingReferences(extra.getId(), demoUserIds);
            if (nonDemoRefs == 0) {
                listingRepository.delete(extra);
            }
        }
        entityManager.flush();

        // 5. Restore demo customer's saved listing
        SavedListing saved = new SavedListing();
        saved.setUser(customer);
        saved.setListing(primaryListing);
        savedListingRepository.save(saved);

        // 6. Restore clean 2-message sample conversation between demo customer and demo provider
        Instant now = Instant.now();
        Conversation conversation = new Conversation();
        conversation.setCustomer(customer);
        conversation.setServiceProvider(provider);
        conversation.setListing(primaryListing);
        conversation.setListingTitleSnapshot(primaryListing.getTitle());
        conversation.setListingCategorySnapshot(primaryListing.getCategory().name());
        conversation.setStatus(ConversationStatus.ACTIVE);
        conversation.setCreatedAt(now.minusSeconds(3600));
        conversation.setUpdatedAt(now.minusSeconds(1800));
        conversation.setLastMessageAt(now.minusSeconds(1800));
        conversation = conversationRepository.save(conversation);

        Message m1 = new Message();
        m1.setConversation(conversation);
        m1.setSender(customer);
        m1.setClientMessageId("demo-seed-msg-1");
        m1.setContent("Hi Naledi, do you have space for one learner from Diepkloof Zone 3 starting next term?");
        m1.setCreatedAt(now.minusSeconds(3500));
        m1.setUpdatedAt(now.minusSeconds(3500));
        messageRepository.save(m1);

        Message m2 = new Message();
        m2.setConversation(conversation);
        m2.setSender(provider);
        m2.setClientMessageId("demo-seed-msg-2");
        m2.setContent("Hi Thabo! Yes, we have 2 morning seats open for Diepkloof Zone 3. Feel free to send your pickup street here.");
        m2.setCreatedAt(now.minusSeconds(1800));
        m2.setUpdatedAt(now.minusSeconds(1800));
        messageRepository.save(m2);

        log.info("Restored portfolio demo accounts (2 non-admin), 4 Soweto listings, 1 saved listing, and 1 sample conversation.");
    }

    private long countNonDemoListingReferences(UUID listingId, List<UUID> demoUserIds) {
        Long nonDemoSaves = entityManager.createQuery(
                        "SELECT COUNT(s) FROM SavedListing s WHERE s.listing.id = :lid AND s.user.userId NOT IN :demoIds",
                        Long.class
                )
                .setParameter("lid", listingId)
                .setParameter("demoIds", demoUserIds)
                .getSingleResult();
        Long nonDemoConvs = entityManager.createQuery(
                        "SELECT COUNT(c) FROM Conversation c WHERE c.listing.id = :lid AND (c.customer.userId NOT IN :demoIds OR c.serviceProvider.userId NOT IN :demoIds)",
                        Long.class
                )
                .setParameter("lid", listingId)
                .setParameter("demoIds", demoUserIds)
                .getSingleResult();
        return (nonDemoSaves == null ? 0L : nonDemoSaves) + (nonDemoConvs == null ? 0L : nonDemoConvs);
    }

    private User restoreDemoUser(
            String email,
            String fullName,
            String phoneNumber,
            Role role,
            String avatarId,
            String rawPassword
    ) {
        if (role == Role.ADMIN) {
            throw new IllegalStateException("DemoDataSeeder must never seed ADMIN accounts.");
        }
        User user = userRepository.findByEmailIgnoreCase(email).orElseGet(User::new);
        user.setEmail(email);
        user.setFullName(fullName);
        user.setPhoneNumber(phoneNumber);
        user.setUserRole(role);
        user.setAvatarId(avatarId);
        user.setAvatarName(null);
        user.setHashedPassword(passwordEncoder.encode(rawPassword));
        if (user.getCreatedAt() == null) {
            user.setCreatedAt(Instant.now());
        }
        return userRepository.save(user);
    }

    private static void applySpec(Listing listing, DemoListingSpec spec) {
        listing.setCategory(spec.category());
        listing.setTitle(spec.title());
        listing.setDescription(spec.description());
        listing.setPriceCents(spec.priceCents());
        listing.setWhatsappNumber(spec.whatsappNumber());
        Point point = GEOMETRY_FACTORY.createPoint(new Coordinate(spec.longitude(), spec.latitude()));
        point.setSRID(4326);
        listing.setLocation(point);
        listing.setAddressText(spec.addressText());
        listing.setCapacity(spec.capacity());
        listing.setActive(true);
    }
}
