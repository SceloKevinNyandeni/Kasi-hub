package co.za.kasihub.messaging;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.messaging.dto.ConversationSummaryDto;
import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.PagedConversationsResponseDto;
import co.za.kasihub.messaging.dto.PagedMessagesResponseDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * End-to-end two-user messaging integration test running against the full Spring context + JPA database.
 * Verifies conversation uniqueness, provider central inbox aggregation across multiple listings,
 * message persistence, read receipts, unread counts, and strict participant isolation.
 */
@SpringBootTest
@ActiveProfiles("test")
class MessagingDatabaseIntegrationTest {

    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);

    @Autowired
    private IMessagingService messagingService;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private MessageReceiptRepository messageReceiptRepository;

    @Autowired
    private ListingRepository listingRepository;

    @Autowired
    private UserRepository userRepository;

    private User customer1;
    private User customer2;
    private User provider;
    private User unrelatedUser;
    private Listing listing1;
    private Listing listing2;

    @BeforeEach
    void setUp() {
        cleanUpDatabase();

        customer1 = saveUser("Sipho Dlamini", "sipho.msg@kasihub.co.za", Role.USER);
        customer2 = saveUser("Zanele Mokoena", "zanele.msg@kasihub.co.za", Role.USER);
        provider = saveUser("Naledi Services", "naledi.msg@kasihub.co.za", Role.SERVICE_PROVIDER);
        unrelatedUser = saveUser("Bongani Outsider", "bongani.msg@kasihub.co.za", Role.USER);

        listing1 = saveListing(provider, "Orlando School Transport", Category.SCHOOL_TRANSPORT);
        listing2 = saveListing(provider, "Diepkloof Driving Lessons", Category.DRIVING_SCHOOL);
    }

    @AfterEach
    void tearDown() {
        cleanUpDatabase();
    }

    private void cleanUpDatabase() {
        messageReceiptRepository.deleteAll();
        messageRepository.deleteAll();
        conversationRepository.deleteAll();
        listingRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User saveUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPhoneNumber("0821234567");
        u.setHashedPassword("$2a$10$dummyhashedpasswordvalueforintegrationtest");
        u.setUserRole(role);
        u.setCreatedAt(Instant.now());
        return userRepository.save(u);
    }

    private Listing saveListing(User owner, String title, Category category) {
        Listing l = new Listing();
        l.setProvider(owner);
        l.setCategory(category);
        l.setTitle(title);
        l.setDescription("Reliable local service");
        l.setPriceCents(55000L);
        l.setWhatsappNumber("27821234567");
        l.setLocation(GEOMETRY_FACTORY.createPoint(new Coordinate(27.9345, -26.2361)));
        l.setAddressText("Orlando East, Soweto");
        l.setActive(true);
        l.setCreatedAt(Instant.now());
        return listingRepository.save(l);
    }

    @Test
    void twoUserEndToEndFlow_centralProviderInboxPersistenceReceiptsAndAccessControl() {
        // 1. Customer 1 starts a conversation on Listing 1 (re-clicking returns the exact same conversation)
        ConversationSummaryDto conv1 = messagingService.startOrGetConversation(customer1.getUserId(), listing1.getId());
        ConversationSummaryDto conv1Again = messagingService.startOrGetConversation(customer1.getUserId(), listing1.getId());
        assertThat(conv1Again.getId()).isEqualTo(conv1.getId());

        // 2. Customer 1 sends a message (with clientMessageId deduplication check)
        SendMessageRequest msg1Req = new SendMessageRequest();
        msg1Req.setContent("Hi Naledi, do you have space for two learners?");
        msg1Req.setClientMessageId("dedup-001");
        MessageDto msg1 = messagingService.sendMessage(conv1.getId(), customer1.getUserId(), msg1Req);
        MessageDto msg1Dup = messagingService.sendMessage(conv1.getId(), customer1.getUserId(), msg1Req);
        assertThat(msg1Dup.getId()).isEqualTo(msg1.getId());

        // 3. Customer 2 starts a conversation with the SAME provider on Listing 2
        ConversationSummaryDto conv2 = messagingService.startOrGetConversation(customer2.getUserId(), listing2.getId());
        assertThat(conv2.getId()).isNotEqualTo(conv1.getId());

        SendMessageRequest msg2Req = new SendMessageRequest();
        msg2Req.setContent("Are weekend driving lessons available?");
        messagingService.sendMessage(conv2.getId(), customer2.getUserId(), msg2Req);

        // 4. Provider opens ONE central inbox and sees enquiries from BOTH listings
        PagedConversationsResponseDto providerInbox =
                messagingService.getInboxConversations(provider.getUserId(), null, 0, 20);
        assertThat(providerInbox.getConversations()).hasSize(2);
        assertThat(messagingService.getUnreadCount(provider.getUserId()).getUnreadCount()).isEqualTo(2L);
        assertThat(providerInbox.getConversations().get(0).getListing().getTitle())
                .isEqualTo("Diepkloof Driving Lessons");
        assertThat(providerInbox.getConversations().get(1).getListing().getTitle())
                .isEqualTo("Orlando School Transport");

        // 5. Provider searches central inbox by listing title
        PagedConversationsResponseDto filtered =
                messagingService.getInboxConversations(provider.getUserId(), "Orlando", 0, 20);
        assertThat(filtered.getConversations()).hasSize(1);
        assertThat(filtered.getConversations().get(0).getId()).isEqualTo(conv1.getId());

        // 6. Provider opens Conversation 1, marks as read, and replies to Customer 1
        assertThat(messagingService.markConversationRead(conv1.getId(), provider.getUserId())).isEqualTo(1);
        assertThat(messagingService.getUnreadCount(provider.getUserId()).getUnreadCount()).isEqualTo(1L);

        SendMessageRequest replyReq = new SendMessageRequest();
        replyReq.setContent("Yes, we still have two seats available.");
        MessageDto reply = messagingService.sendMessage(conv1.getId(), provider.getUserId(), replyReq);
        assertThat(reply.getSenderId()).isEqualTo(provider.getUserId());

        // 7. Customer 1 reloads message history and sees both messages in chronological order with READ status on msg1
        PagedMessagesResponseDto history = messagingService.getMessages(conv1.getId(), customer1.getUserId(), 0, 30, null);
        assertThat(history.getMessages()).hasSize(2);
        assertThat(history.getMessages().get(0).getStatus()).isEqualTo("READ");
        assertThat(history.getMessages().get(1).getContent()).isEqualTo("Yes, we still have two seats available.");
        assertThat(messagingService.getUnreadCount(customer1.getUserId()).getUnreadCount()).isEqualTo(1L);

        // 8. Unrelated user cannot view or send to Conversation 1
        assertThatThrownBy(() -> messagingService.getConversation(conv1.getId(), unrelatedUser.getUserId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> messagingService.getMessages(conv1.getId(), unrelatedUser.getUserId(), 0, 30, null))
                .isInstanceOf(AccessDeniedException.class);
    }
}
