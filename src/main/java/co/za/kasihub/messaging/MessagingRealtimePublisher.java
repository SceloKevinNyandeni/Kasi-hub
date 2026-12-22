package co.za.kasihub.messaging;

import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.ReceiptEventDto;
import co.za.kasihub.messaging.dto.TypingEventDto;
import co.za.kasihub.messaging.dto.UnreadCountDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Isolates STOMP user-queue broadcasts behind an optional ObjectProvider so
 * messaging business logic works cleanly both with WebSockets enabled and in unit tests.
 */
@Component
public class MessagingRealtimePublisher {

    public static final String USER_MESSAGES_QUEUE = "/queue/messages";
    public static final String USER_RECEIPTS_QUEUE = "/queue/receipts";
    public static final String USER_UNREAD_QUEUE = "/queue/unread";
    public static final String USER_TYPING_QUEUE = "/queue/typing";

    private static final Logger log = LoggerFactory.getLogger(MessagingRealtimePublisher.class);

    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    public MessagingRealtimePublisher(ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider) {
        this.messagingTemplateProvider = messagingTemplateProvider;
    }

    public void publishNewMessage(UUID recipientUserId, UUID senderUserId, MessageDto message) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null || message == null) return;

        if (recipientUserId != null) {
            safeSend(template, recipientUserId.toString(), USER_MESSAGES_QUEUE, message);
        }
        if (senderUserId != null && !senderUserId.equals(recipientUserId)) {
            safeSend(template, senderUserId.toString(), USER_MESSAGES_QUEUE, message);
        }
    }

    public void publishReceipt(UUID targetUserId, ReceiptEventDto receiptEvent) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null || targetUserId == null || receiptEvent == null) return;
        safeSend(template, targetUserId.toString(), USER_RECEIPTS_QUEUE, receiptEvent);
    }

    public void publishUnreadCount(UUID targetUserId, long unreadCount) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null || targetUserId == null) return;
        safeSend(template, targetUserId.toString(), USER_UNREAD_QUEUE, new UnreadCountDto(unreadCount));
    }

    public void publishTyping(UUID targetUserId, TypingEventDto typingEvent) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null || targetUserId == null || typingEvent == null) return;
        safeSend(template, targetUserId.toString(), USER_TYPING_QUEUE, typingEvent);
    }

    private void safeSend(SimpMessagingTemplate template, String userPrincipal, String destination, Object payload) {
        try {
            template.convertAndSendToUser(userPrincipal, destination, payload);
        } catch (RuntimeException ex) {
            // Never log message content or sensitive payloads
            log.debug("Realtime broadcast skipped for destination={}: {}", destination, ex.getClass().getSimpleName());
        }
    }
}
