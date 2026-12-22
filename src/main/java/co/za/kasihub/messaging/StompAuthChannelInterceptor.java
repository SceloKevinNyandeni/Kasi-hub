package co.za.kasihub.messaging;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces authentication and conversation-participant authorization on inbound STOMP frames.
 * Prevents users from subscribing to or sending to conversations they do not participate in.
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final Set<String> ALLOWED_USER_QUEUES = Set.of(
            "/user/queue/messages",
            "/user/queue/receipts",
            "/user/queue/unread",
            "/user/queue/typing"
    );

    private static final Pattern TOPIC_CONVERSATION_PATTERN =
            Pattern.compile("^/topic/conversations/([0-9a-fA-F\\-]{36})(?:/[a-z]+)?$");

    private static final Pattern APP_CONVERSATION_PATTERN =
            Pattern.compile("^/app/conversations/([0-9a-fA-F\\-]{36})/(send|typing)$");

    private final IMessagingService messagingService;

    public StompAuthChannelInterceptor(IMessagingService messagingService) {
        this.messagingService = messagingService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            requireAuthenticatedUserId(accessor.getUser());
            return message;
        }

        if (command == StompCommand.SUBSCRIBE) {
            UUID userId = requireAuthenticatedUserId(accessor.getUser());
            String destination = accessor.getDestination();
            if (destination == null || destination.isBlank()) {
                throw new AccessDeniedException("Subscription destination is required.");
            }
            if (ALLOWED_USER_QUEUES.contains(destination)) {
                return message;
            }
            Matcher topicMatcher = TOPIC_CONVERSATION_PATTERN.matcher(destination);
            if (topicMatcher.matches()) {
                UUID conversationId = parseUuidOrDeny(topicMatcher.group(1));
                if (!messagingService.isParticipant(conversationId, userId)) {
                    throw new AccessDeniedException("Not authorized to subscribe to this conversation.");
                }
                return message;
            }
            throw new AccessDeniedException("Subscription destination is not permitted.");
        }

        if (command == StompCommand.SEND) {
            UUID userId = requireAuthenticatedUserId(accessor.getUser());
            String destination = accessor.getDestination();
            if (destination == null || destination.isBlank()) {
                throw new AccessDeniedException("Destination is required.");
            }
            Matcher appMatcher = APP_CONVERSATION_PATTERN.matcher(destination);
            if (appMatcher.matches()) {
                UUID conversationId = parseUuidOrDeny(appMatcher.group(1));
                if (!messagingService.isParticipant(conversationId, userId)) {
                    throw new AccessDeniedException("Not authorized to send to this conversation.");
                }
                return message;
            }
            throw new AccessDeniedException("Send destination is not permitted.");
        }

        return message;
    }

    private static UUID requireAuthenticatedUserId(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new AccessDeniedException("WebSocket authentication is required.");
        }
        return parseUuidOrDeny(principal.getName());
    }

    private static UUID parseUuidOrDeny(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw new AccessDeniedException("Invalid authenticated principal or conversation identifier.");
        }
    }
}
