package co.za.kasihub.messaging;

import co.za.kasihub.messaging.dto.ConversationSummaryDto;
import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.PagedConversationsResponseDto;
import co.za.kasihub.messaging.dto.PagedMessagesResponseDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import co.za.kasihub.messaging.dto.UnreadCountDto;

import java.time.Instant;
import java.util.UUID;

public interface IMessagingService {

    ConversationSummaryDto startOrGetConversation(UUID customerId, UUID listingId);

    PagedConversationsResponseDto getInboxConversations(UUID userId, String query, int page, int size);

    ConversationSummaryDto getConversation(UUID conversationId, UUID userId);

    PagedMessagesResponseDto getMessages(UUID conversationId, UUID userId, int page, int size, Instant after);

    MessageDto sendMessage(UUID conversationId, UUID senderId, SendMessageRequest request);

    int markConversationDelivered(UUID conversationId, UUID recipientId);

    int markConversationRead(UUID conversationId, UUID recipientId);

    ConversationSummaryDto updateConversationStatus(UUID conversationId, UUID userId, ConversationStatus status);

    UnreadCountDto getUnreadCount(UUID userId);

    boolean isParticipant(UUID conversationId, UUID userId);

    void publishTypingIndicator(UUID conversationId, UUID senderId, boolean typing);
}
