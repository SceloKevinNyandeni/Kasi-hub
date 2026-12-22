package co.za.kasihub.messaging;

import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.User;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Repository.ListingRepository;
import co.za.kasihub.Repository.UserRepository;
import co.za.kasihub.messaging.dto.ConversationSummaryDto;
import co.za.kasihub.messaging.dto.ListingContextDto;
import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.PagedConversationsResponseDto;
import co.za.kasihub.messaging.dto.PagedMessagesResponseDto;
import co.za.kasihub.messaging.dto.ParticipantDto;
import co.za.kasihub.messaging.dto.ReceiptEventDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import co.za.kasihub.messaging.dto.TypingEventDto;
import co.za.kasihub.messaging.dto.UnreadCountDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class MessagingService implements IMessagingService {

    public static final int MAX_MESSAGE_LENGTH = 2000;
    public static final int DEFAULT_INBOX_PAGE_SIZE = 20;
    public static final int MAX_INBOX_PAGE_SIZE = 50;
    public static final int DEFAULT_MESSAGES_PAGE_SIZE = 30;
    public static final int MAX_MESSAGES_PAGE_SIZE = 100;
    private static final int MAX_SEARCH_SCAN = 200;
    private static final int MAX_PREVIEW_LENGTH = 120;

    private static final Logger log = LoggerFactory.getLogger(MessagingService.class);

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final MessageReceiptRepository messageReceiptRepository;
    private final UserRepository userRepository;
    private final ListingRepository listingRepository;
    private final MessagingRealtimePublisher realtimePublisher;

    public MessagingService(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository,
            MessageReceiptRepository messageReceiptRepository,
            UserRepository userRepository,
            ListingRepository listingRepository,
            MessagingRealtimePublisher realtimePublisher
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.messageReceiptRepository = messageReceiptRepository;
        this.userRepository = userRepository;
        this.listingRepository = listingRepository;
        this.realtimePublisher = realtimePublisher;
    }

    @Override
    @Transactional
    public ConversationSummaryDto startOrGetConversation(UUID customerId, UUID listingId) {
        if (customerId == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }
        if (listingId == null) {
            throw new IllegalArgumentException("Listing ID is required.");
        }

        User customer = userRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("User account not found."));

        Listing listing = listingRepository.findByIdWithProvider(listingId)
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found with id: " + listingId));

        User provider = listing.getProvider();
        if (provider == null) {
            throw new IllegalArgumentException("This listing does not have an assigned service provider.");
        }
        if (provider.getUserId().equals(customer.getUserId())) {
            throw new IllegalArgumentException("You cannot start a conversation on your own listing.");
        }

        Optional<Conversation> existing = conversationRepository.findByCustomerAndProviderAndListing(
                customer.getUserId(),
                provider.getUserId(),
                listing.getId()
        );
        if (existing.isPresent()) {
            return buildSummaryForSingle(existing.get(), customerId);
        }

        if (!listing.isActive()) {
            throw new IllegalArgumentException("This listing is currently inactive and cannot accept new enquiries.");
        }

        Conversation conversation = new Conversation();
        conversation.setCustomer(customer);
        conversation.setServiceProvider(provider);
        conversation.setListing(listing);
        conversation.setListingTitleSnapshot(truncate(listing.getTitle(), 150));
        conversation.setListingCategorySnapshot(
                listing.getCategory() != null ? listing.getCategory().name() : null
        );
        conversation.setStatus(ConversationStatus.ACTIVE);

        Conversation saved;
        try {
            saved = conversationRepository.saveAndFlush(conversation);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent duplicate start request: retrieve the persisted conversation
            saved = conversationRepository.findByCustomerAndProviderAndListing(
                    customer.getUserId(),
                    provider.getUserId(),
                    listing.getId()
            ).orElseThrow(() -> ex);
        }

        log.info("Conversation ready conversationId={} listingId={}", saved.getId(), listing.getId());
        return buildSummaryForSingle(saved, customerId);
    }

    @Override
    public PagedConversationsResponseDto getInboxConversations(UUID userId, String query, int page, int size) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size <= 0 ? DEFAULT_INBOX_PAGE_SIZE : size, MAX_INBOX_PAGE_SIZE));
        String normalizedQuery = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";

        if (normalizedQuery.isEmpty()) {
            Page<Conversation> conversationPage = conversationRepository.findForParticipant(
                    userId,
                    PageRequest.of(safePage, safeSize)
            );
            List<ConversationSummaryDto> summaries = buildSummaries(conversationPage.getContent(), userId);
            return PagedConversationsResponseDto.builder()
                    .conversations(summaries)
                    .page(safePage)
                    .size(safeSize)
                    .totalElements(conversationPage.getTotalElements())
                    .hasMore(conversationPage.hasNext())
                    .build();
        }

        Page<Conversation> candidatePage = conversationRepository.findForParticipant(
                userId,
                PageRequest.of(0, MAX_SEARCH_SCAN)
        );
        List<ConversationSummaryDto> allSummaries = buildSummaries(candidatePage.getContent(), userId);
        List<ConversationSummaryDto> filtered = allSummaries.stream()
                .filter(summary -> matchesSearchQuery(summary, normalizedQuery))
                .toList();

        int fromIndex = Math.min(safePage * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());
        List<ConversationSummaryDto> slice = filtered.subList(fromIndex, toIndex);

        return PagedConversationsResponseDto.builder()
                .conversations(slice)
                .page(safePage)
                .size(safeSize)
                .totalElements(filtered.size())
                .hasMore(toIndex < filtered.size())
                .build();
    }

    @Override
    public ConversationSummaryDto getConversation(UUID conversationId, UUID userId) {
        Conversation conversation = requireParticipant(conversationId, userId);
        return buildSummaryForSingle(conversation, userId);
    }

    @Override
    public PagedMessagesResponseDto getMessages(UUID conversationId, UUID userId, int page, int size, Instant after) {
        requireParticipant(conversationId, userId);

        if (after != null) {
            List<Message> newer = messageRepository.findNewerMessages(conversationId, after);
            List<MessageDto> dtos = mapMessagesWithReceipts(newer);
            return PagedMessagesResponseDto.builder()
                    .messages(dtos)
                    .page(0)
                    .size(dtos.size())
                    .totalElements(dtos.size())
                    .hasMore(false)
                    .build();
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size <= 0 ? DEFAULT_MESSAGES_PAGE_SIZE : size, MAX_MESSAGES_PAGE_SIZE));
        Page<Message> messagePage = messageRepository.findPageByConversationId(
                conversationId,
                PageRequest.of(safePage, safeSize)
        );

        List<Message> chronological = new ArrayList<>(messagePage.getContent());
        Collections.reverse(chronological);

        return PagedMessagesResponseDto.builder()
                .messages(mapMessagesWithReceipts(chronological))
                .page(safePage)
                .size(safeSize)
                .totalElements(messagePage.getTotalElements())
                .hasMore(messagePage.hasNext())
                .build();
    }

    @Override
    @Transactional
    public MessageDto sendMessage(UUID conversationId, UUID senderId, SendMessageRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Message payload is required.");
        }
        Conversation conversation = requireParticipant(conversationId, senderId);
        if (conversation.getStatus() != ConversationStatus.ACTIVE) {
            throw new IllegalArgumentException("This conversation is closed. Reopen it to send new messages.");
        }

        String trimmedContent = request.getContent() == null ? "" : request.getContent().trim();
        if (trimmedContent.isEmpty()) {
            throw new IllegalArgumentException("Message content cannot be blank.");
        }
        if (trimmedContent.length() > MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Message must not exceed " + MAX_MESSAGE_LENGTH + " characters.");
        }

        String clientMessageId = normalizeClientMessageId(request.getClientMessageId());
        if (clientMessageId != null) {
            Optional<Message> duplicate = messageRepository.findByClientMessageId(
                    conversationId,
                    senderId,
                    clientMessageId
            );
            if (duplicate.isPresent()) {
                return mapSingleMessageWithReceipt(duplicate.get());
            }
        }

        User sender = senderId.equals(conversation.getCustomer().getUserId())
                ? conversation.getCustomer()
                : conversation.getServiceProvider();
        User recipient = senderId.equals(conversation.getCustomer().getUserId())
                ? conversation.getServiceProvider()
                : conversation.getCustomer();

        Instant now = Instant.now();
        Message message = new Message();
        message.setConversation(conversation);
        message.setSender(sender);
        message.setClientMessageId(clientMessageId);
        message.setContent(trimmedContent);
        message.setCreatedAt(now);
        message.setUpdatedAt(now);

        Message savedMessage;
        try {
            savedMessage = messageRepository.saveAndFlush(message);
        } catch (DataIntegrityViolationException ex) {
            if (clientMessageId != null) {
                Optional<Message> existing = messageRepository.findByClientMessageId(
                        conversationId,
                        senderId,
                        clientMessageId
                );
                if (existing.isPresent()) {
                    return mapSingleMessageWithReceipt(existing.get());
                }
            }
            throw ex;
        }

        MessageReceipt receipt = new MessageReceipt();
        receipt.setMessage(savedMessage);
        receipt.setRecipient(recipient);
        MessageReceipt savedReceipt = messageReceiptRepository.saveAndFlush(receipt);

        conversation.setLastMessageAt(savedMessage.getCreatedAt());
        conversationRepository.save(conversation);

        MessageDto messageDto = MessageDto.fromEntity(savedMessage, savedReceipt);
        UUID recipientId = recipient.getUserId();
        long recipientUnread = messageReceiptRepository.countTotalUnreadForRecipient(recipientId);

        runAfterCommit(() -> {
            realtimePublisher.publishNewMessage(recipientId, senderId, messageDto);
            realtimePublisher.publishUnreadCount(recipientId, recipientUnread);
        });

        // Never log message content for user privacy
        log.debug("Message persisted conversationId={} messageId={}", conversationId, savedMessage.getId());
        return messageDto;
    }

    @Override
    @Transactional
    public int markConversationDelivered(UUID conversationId, UUID recipientId) {
        Conversation conversation = requireParticipant(conversationId, recipientId);
        Instant now = Instant.now();
        int updated = messageReceiptRepository.markConversationDelivered(conversationId, recipientId, now);
        if (updated > 0) {
            UUID otherUserId = conversation.otherParticipantId(recipientId);
            ReceiptEventDto event = ReceiptEventDto.builder()
                    .conversationId(conversationId)
                    .actorUserId(recipientId)
                    .receiptType("DELIVERED")
                    .timestamp(now)
                    .build();
            runAfterCommit(() -> realtimePublisher.publishReceipt(otherUserId, event));
        }
        return updated;
    }

    @Override
    @Transactional
    public int markConversationRead(UUID conversationId, UUID recipientId) {
        Conversation conversation = requireParticipant(conversationId, recipientId);
        Instant now = Instant.now();
        int updated = messageReceiptRepository.markConversationRead(conversationId, recipientId, now);
        if (updated > 0) {
            UUID otherUserId = conversation.otherParticipantId(recipientId);
            long remainingUnread = messageReceiptRepository.countTotalUnreadForRecipient(recipientId);
            ReceiptEventDto event = ReceiptEventDto.builder()
                    .conversationId(conversationId)
                    .actorUserId(recipientId)
                    .receiptType("READ")
                    .timestamp(now)
                    .build();
            runAfterCommit(() -> {
                realtimePublisher.publishReceipt(otherUserId, event);
                realtimePublisher.publishUnreadCount(recipientId, remainingUnread);
            });
        }
        return updated;
    }

    @Override
    @Transactional
    public ConversationSummaryDto updateConversationStatus(
            UUID conversationId,
            UUID userId,
            ConversationStatus status
    ) {
        if (status == null) {
            throw new IllegalArgumentException("Conversation status is required.");
        }
        Conversation conversation = requireParticipant(conversationId, userId);
        conversation.setStatus(status);
        Conversation saved = conversationRepository.saveAndFlush(conversation);
        return buildSummaryForSingle(saved, userId);
    }

    @Override
    public UnreadCountDto getUnreadCount(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }
        return new UnreadCountDto(messageReceiptRepository.countTotalUnreadForRecipient(userId));
    }

    @Override
    public boolean isParticipant(UUID conversationId, UUID userId) {
        if (conversationId == null || userId == null) {
            return false;
        }
        return conversationRepository.isParticipant(conversationId, userId);
    }

    @Override
    public void publishTypingIndicator(UUID conversationId, UUID senderId, boolean typing) {
        Conversation conversation = requireParticipant(conversationId, senderId);
        if (conversation.getStatus() != ConversationStatus.ACTIVE) {
            return;
        }
        User sender = senderId.equals(conversation.getCustomer().getUserId())
                ? conversation.getCustomer()
                : conversation.getServiceProvider();
        UUID recipientId = conversation.otherParticipantId(senderId);

        TypingEventDto event = TypingEventDto.builder()
                .conversationId(conversationId)
                .senderId(senderId)
                .senderName(sender != null ? sender.getFullName() : null)
                .typing(typing)
                .build();
        realtimePublisher.publishTyping(recipientId, event);
    }

    private Conversation requireParticipant(UUID conversationId, UUID userId) {
        if (conversationId == null) {
            throw new IllegalArgumentException("Conversation ID is required.");
        }
        if (userId == null) {
            throw new AccessDeniedException("Authentication is required.");
        }
        Conversation conversation = conversationRepository.findByIdWithParticipants(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found."));
        if (!conversation.involvesUser(userId)) {
            throw new AccessDeniedException("You do not have permission to access this conversation.");
        }
        return conversation;
    }

    private ConversationSummaryDto buildSummaryForSingle(Conversation conversation, UUID viewerId) {
        return buildSummaries(List.of(conversation), viewerId).get(0);
    }

    private List<ConversationSummaryDto> buildSummaries(List<Conversation> conversations, UUID viewerId) {
        if (conversations == null || conversations.isEmpty()) {
            return List.of();
        }
        List<UUID> conversationIds = conversations.stream().map(Conversation::getId).toList();

        Map<UUID, Message> latestByConversation = new HashMap<>();
        for (Message message : messageRepository.findLatestMessagesForConversations(conversationIds)) {
            UUID convId = message.getConversation().getId();
            latestByConversation.putIfAbsent(convId, message);
        }

        Map<UUID, Long> unreadByConversation = new HashMap<>();
        for (Object[] row : messageReceiptRepository.countUnreadByConversationForRecipient(viewerId, conversationIds)) {
            if (row != null && row.length >= 2 && row[0] instanceof UUID convId && row[1] instanceof Number count) {
                unreadByConversation.put(convId, count.longValue());
            }
        }

        List<ConversationSummaryDto> result = new ArrayList<>(conversations.size());
        for (Conversation conversation : conversations) {
            boolean viewerIsProvider = conversation.getServiceProvider() != null
                    && viewerId.equals(conversation.getServiceProvider().getUserId());
            User other = viewerIsProvider ? conversation.getCustomer() : conversation.getServiceProvider();
            Message latest = latestByConversation.get(conversation.getId());

            result.add(ConversationSummaryDto.builder()
                    .id(conversation.getId())
                    .status(conversation.getStatus())
                    .otherParticipant(ParticipantDto.fromUser(other))
                    .customer(ParticipantDto.fromUser(conversation.getCustomer()))
                    .serviceProvider(ParticipantDto.fromUser(conversation.getServiceProvider()))
                    .listing(ListingContextDto.fromConversation(conversation))
                    .lastMessagePreview(latest != null ? truncate(latest.getContent(), MAX_PREVIEW_LENGTH) : null)
                    .lastMessageSenderId(latest != null && latest.getSender() != null ? latest.getSender().getUserId() : null)
                    .lastMessageAt(latest != null ? latest.getCreatedAt() : conversation.getLastMessageAt())
                    .createdAt(conversation.getCreatedAt())
                    .unreadCount(unreadByConversation.getOrDefault(conversation.getId(), 0L))
                    .viewerIsProvider(viewerIsProvider)
                    .build());
        }
        return result;
    }

    private List<MessageDto> mapMessagesWithReceipts(List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        List<UUID> messageIds = messages.stream().map(Message::getId).toList();
        Map<UUID, MessageReceipt> receiptByMessageId = new HashMap<>();
        for (MessageReceipt receipt : messageReceiptRepository.findByMessageIds(messageIds)) {
            receiptByMessageId.putIfAbsent(receipt.getMessage().getId(), receipt);
        }
        return messages.stream()
                .map(msg -> MessageDto.fromEntity(msg, receiptByMessageId.get(msg.getId())))
                .toList();
    }

    private MessageDto mapSingleMessageWithReceipt(Message message) {
        List<MessageReceipt> receipts = messageReceiptRepository.findByMessageIds(List.of(message.getId()));
        MessageReceipt receipt = receipts.isEmpty() ? null : receipts.get(0);
        return MessageDto.fromEntity(message, receipt);
    }

    private static boolean matchesSearchQuery(ConversationSummaryDto summary, String query) {
        if (containsIgnoreCase(summary.getOtherParticipant() != null ? summary.getOtherParticipant().getFullName() : null, query)) {
            return true;
        }
        if (summary.getListing() != null) {
            if (containsIgnoreCase(summary.getListing().getTitle(), query)) return true;
            if (containsIgnoreCase(summary.getListing().getCategoryDisplayName(), query)) return true;
        }
        return containsIgnoreCase(summary.getLastMessagePreview(), query);
    }

    private static boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    private static String normalizeClientMessageId(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > 64) {
            throw new IllegalArgumentException("Client message ID must not exceed 64 characters.");
        }
        return trimmed;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return "";
        String trimmed = value.trim();
        if (trimmed.length() <= maxLen) return trimmed;
        return trimmed.substring(0, maxLen);
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
