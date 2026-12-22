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
import co.za.kasihub.messaging.dto.ReceiptEventDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessagingServiceTest {

    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private MessageReceiptRepository messageReceiptRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ListingRepository listingRepository;
    @Mock
    private MessagingRealtimePublisher realtimePublisher;

    private MessagingService messagingService;

    private User customer;
    private User provider;
    private User outsider;
    private Listing listingA;
    private Listing listingB;

    @BeforeEach
    void setUp() {
        messagingService = new MessagingService(
                conversationRepository,
                messageRepository,
                messageReceiptRepository,
                userRepository,
                listingRepository,
                realtimePublisher
        );

        customer = makeUser(UUID.randomUUID(), "Thabo Customer", Role.USER);
        provider = makeUser(UUID.randomUUID(), "Naledi Provider", Role.SERVICE_PROVIDER);
        outsider = makeUser(UUID.randomUUID(), "Outsider User", Role.USER);

        listingA = makeListing(UUID.randomUUID(), provider, "Soweto School Transport", Category.SCHOOL_TRANSPORT, true);
        listingB = makeListing(UUID.randomUUID(), provider, "Orlando Backroom Rental", Category.BACKROOM, true);
    }

    private User makeUser(UUID id, String name, Role role) {
        User u = new User();
        u.setUserId(id);
        u.setFullName(name);
        u.setEmail(name.toLowerCase().replace(" ", ".") + "@kasihub.co.za");
        u.setPhoneNumber("0821234567");
        u.setUserRole(role);
        return u;
    }

    private Listing makeListing(UUID id, User owner, String title, Category category, boolean active) {
        Listing l = new Listing();
        l.setId(id);
        l.setProvider(owner);
        l.setTitle(title);
        l.setCategory(category);
        l.setPriceCents(65000L);
        l.setActive(active);
        return l;
    }

    private Conversation makeConversation(UUID id, User cust, User prov, Listing listing) {
        Conversation c = new Conversation();
        c.setId(id);
        c.setCustomer(cust);
        c.setServiceProvider(prov);
        c.setListing(listing);
        c.setListingTitleSnapshot(listing != null ? listing.getTitle() : "Removed Service");
        c.setListingCategorySnapshot(listing != null && listing.getCategory() != null ? listing.getCategory().name() : "BACKROOM");
        c.setStatus(ConversationStatus.ACTIVE);
        c.setCreatedAt(Instant.now());
        c.setUpdatedAt(Instant.now());
        return c;
    }

    @Test
    void startOrGetConversation_createsNewConversationAndReusesExisting() {
        UUID convId = UUID.randomUUID();
        when(userRepository.findById(customer.getUserId())).thenReturn(Optional.of(customer));
        when(listingRepository.findByIdWithProvider(listingA.getId())).thenReturn(Optional.of(listingA));
        when(conversationRepository.findByCustomerAndProviderAndListing(
                customer.getUserId(), provider.getUserId(), listingA.getId()
        )).thenReturn(Optional.empty());
        when(conversationRepository.saveAndFlush(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(convId);
            c.setCreatedAt(Instant.now());
            return c;
        });
        when(messageRepository.findLatestMessagesForConversations(anyCollection())).thenReturn(List.of());
        when(messageReceiptRepository.countUnreadByConversationForRecipient(eq(customer.getUserId()), anyCollection()))
                .thenReturn(List.of());

        ConversationSummaryDto created = messagingService.startOrGetConversation(customer.getUserId(), listingA.getId());
        assertThat(created.getId()).isEqualTo(convId);
        assertThat(created.getListing().getTitle()).isEqualTo("Soweto School Transport");
        assertThat(created.getOtherParticipant().getUserId()).isEqualTo(provider.getUserId());
        assertThat(created.isViewerIsProvider()).isFalse();

        // Second call retrieves the existing conversation instead of creating a duplicate
        Conversation existing = makeConversation(convId, customer, provider, listingA);
        when(conversationRepository.findByCustomerAndProviderAndListing(
                customer.getUserId(), provider.getUserId(), listingA.getId()
        )).thenReturn(Optional.of(existing));

        ConversationSummaryDto reused = messagingService.startOrGetConversation(customer.getUserId(), listingA.getId());
        assertThat(reused.getId()).isEqualTo(convId);
        verify(conversationRepository).saveAndFlush(any(Conversation.class)); // still only once
    }

    @Test
    void startOrGetConversation_rejectsProviderMessagingOwnListingAndInactiveNewListing() {
        when(userRepository.findById(provider.getUserId())).thenReturn(Optional.of(provider));
        when(listingRepository.findByIdWithProvider(listingA.getId())).thenReturn(Optional.of(listingA));

        assertThatThrownBy(() -> messagingService.startOrGetConversation(provider.getUserId(), listingA.getId()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("own listing");

        Listing inactive = makeListing(UUID.randomUUID(), provider, "Paused Daycare", Category.DAYCARE, false);
        when(userRepository.findById(customer.getUserId())).thenReturn(Optional.of(customer));
        when(listingRepository.findByIdWithProvider(inactive.getId())).thenReturn(Optional.of(inactive));
        when(conversationRepository.findByCustomerAndProviderAndListing(
                customer.getUserId(), provider.getUserId(), inactive.getId()
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() -> messagingService.startOrGetConversation(customer.getUserId(), inactive.getId()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void providerCentralInbox_aggregatesConversationsAcrossMultipleListings() {
        Conversation convA = makeConversation(UUID.randomUUID(), customer, provider, listingA);
        Conversation convB = makeConversation(UUID.randomUUID(), outsider, provider, listingB);

        when(conversationRepository.findForParticipant(eq(provider.getUserId()), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(convB, convA)));

        Message latestA = new Message();
        latestA.setId(UUID.randomUUID());
        latestA.setConversation(convA);
        latestA.setSender(customer);
        latestA.setContent("Morning pickup available?");
        latestA.setCreatedAt(Instant.now().minusSeconds(60));

        Message latestB = new Message();
        latestB.setId(UUID.randomUUID());
        latestB.setConversation(convB);
        latestB.setSender(outsider);
        latestB.setContent("Is the backroom still open?");
        latestB.setCreatedAt(Instant.now());

        when(messageRepository.findLatestMessagesForConversations(anyCollection()))
                .thenReturn(List.of(latestB, latestA));
        when(messageReceiptRepository.countUnreadByConversationForRecipient(eq(provider.getUserId()), anyCollection()))
                .thenReturn(List.of(
                        new Object[]{convA.getId(), 1L},
                        new Object[]{convB.getId(), 2L}
                ));

        PagedConversationsResponseDto inbox = messagingService.getInboxConversations(provider.getUserId(), null, 0, 20);
        assertThat(inbox.getConversations()).hasSize(2);
        assertThat(inbox.getConversations().get(0).getListing().getTitle()).isEqualTo("Orlando Backroom Rental");
        assertThat(inbox.getConversations().get(0).getUnreadCount()).isEqualTo(2L);
        assertThat(inbox.getConversations().get(0).isViewerIsProvider()).isTrue();
        assertThat(inbox.getConversations().get(1).getListing().getTitle()).isEqualTo("Soweto School Transport");
        assertThat(inbox.getConversations().get(1).getUnreadCount()).isEqualTo(1L);
    }

    @Test
    void nonParticipant_isDeniedAccessToConversationAndMessages() {
        Conversation conv = makeConversation(UUID.randomUUID(), customer, provider, listingA);
        when(conversationRepository.findByIdWithParticipants(conv.getId())).thenReturn(Optional.of(conv));

        assertThatThrownBy(() -> messagingService.getConversation(conv.getId(), outsider.getUserId()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> messagingService.getMessages(conv.getId(), outsider.getUserId(), 0, 20, null))
                .isInstanceOf(AccessDeniedException.class);

        SendMessageRequest req = new SendMessageRequest();
        req.setContent("Unauthorized injection");
        assertThatThrownBy(() -> messagingService.sendMessage(conv.getId(), outsider.getUserId(), req))
                .isInstanceOf(AccessDeniedException.class);
        verify(messageRepository, never()).saveAndFlush(any());
    }

    @Test
    void sendMessage_persistsCreatesReceiptDeduplicatesAndPublishesRealtimeEvents() {
        Conversation conv = makeConversation(UUID.randomUUID(), customer, provider, listingA);
        when(conversationRepository.findByIdWithParticipants(conv.getId())).thenReturn(Optional.of(conv));
        when(messageRepository.findByClientMessageId(conv.getId(), customer.getUserId(), "client-123"))
                .thenReturn(Optional.empty());

        UUID msgId = UUID.randomUUID();
        when(messageRepository.saveAndFlush(any(Message.class))).thenAnswer(inv -> {
            Message m = inv.getArgument(0);
            m.setId(msgId);
            return m;
        });
        when(messageReceiptRepository.saveAndFlush(any(MessageReceipt.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageReceiptRepository.countTotalUnreadForRecipient(provider.getUserId())).thenReturn(1L);

        SendMessageRequest req = new SendMessageRequest();
        req.setContent("  Hello, do you cover Diepkloof?  ");
        req.setClientMessageId("client-123");

        MessageDto sent = messagingService.sendMessage(conv.getId(), customer.getUserId(), req);
        assertThat(sent.getId()).isEqualTo(msgId);
        assertThat(sent.getContent()).isEqualTo("Hello, do you cover Diepkloof?");
        assertThat(sent.getSenderId()).isEqualTo(customer.getUserId());
        assertThat(sent.getStatus()).isEqualTo("SENT");

        verify(realtimePublisher).publishNewMessage(eq(provider.getUserId()), eq(customer.getUserId()), any(MessageDto.class));
        verify(realtimePublisher).publishUnreadCount(provider.getUserId(), 1L);

        // Closed conversation rejects new messages
        conv.setStatus(ConversationStatus.CLOSED);
        assertThatThrownBy(() -> messagingService.sendMessage(conv.getId(), customer.getUserId(), req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("closed");
    }

    @Test
    void markRead_updatesReceiptsAndBroadcastsReadEventAndUnreadCount() {
        Conversation conv = makeConversation(UUID.randomUUID(), customer, provider, listingA);
        when(conversationRepository.findByIdWithParticipants(conv.getId())).thenReturn(Optional.of(conv));
        when(messageReceiptRepository.markConversationRead(eq(conv.getId()), eq(provider.getUserId()), any(Instant.class)))
                .thenReturn(2);
        when(messageReceiptRepository.countTotalUnreadForRecipient(provider.getUserId())).thenReturn(0L);

        int updated = messagingService.markConversationRead(conv.getId(), provider.getUserId());
        assertThat(updated).isEqualTo(2);

        ArgumentCaptor<ReceiptEventDto> captor = ArgumentCaptor.forClass(ReceiptEventDto.class);
        verify(realtimePublisher).publishReceipt(eq(customer.getUserId()), captor.capture());
        assertThat(captor.getValue().getReceiptType()).isEqualTo("READ");
        assertThat(captor.getValue().getConversationId()).isEqualTo(conv.getId());
        verify(realtimePublisher).publishUnreadCount(provider.getUserId(), 0L);
    }

    @Test
    void getMessages_withAfterTimestamp_fetchesOnlyMissedMessagesAscending() {
        Conversation conv = makeConversation(UUID.randomUUID(), customer, provider, listingA);
        Instant since = Instant.now().minusSeconds(30);
        Message newer = new Message();
        newer.setId(UUID.randomUUID());
        newer.setConversation(conv);
        newer.setSender(provider);
        newer.setContent("Yes, pickup is at 06:30.");
        newer.setCreatedAt(Instant.now());

        when(conversationRepository.findByIdWithParticipants(conv.getId())).thenReturn(Optional.of(conv));
        when(messageRepository.findNewerMessages(conv.getId(), since)).thenReturn(List.of(newer));
        when(messageReceiptRepository.findByMessageIds(List.of(newer.getId()))).thenReturn(List.of());

        PagedMessagesResponseDto response = messagingService.getMessages(conv.getId(), customer.getUserId(), 0, 30, since);
        assertThat(response.getMessages()).hasSize(1);
        assertThat(response.getMessages().get(0).getContent()).isEqualTo("Yes, pickup is at 06:30.");
    }
}
