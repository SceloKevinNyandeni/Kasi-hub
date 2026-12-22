package co.za.kasihub.messaging;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import co.za.kasihub.messaging.dto.TypingEventDto;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.UUID;

/**
 * Handles STOMP real-time messaging commands from authenticated participants.
 * Always derives sender identity from the authenticated WebSocket Principal.
 */
@Controller
public class MessagingWebSocketController {

    private final IMessagingService messagingService;
    private final ObjectProvider<ApiRateLimiter> apiRateLimiterProvider;

    public MessagingWebSocketController(
            IMessagingService messagingService,
            ObjectProvider<ApiRateLimiter> apiRateLimiterProvider
    ) {
        this.messagingService = messagingService;
        this.apiRateLimiterProvider = apiRateLimiterProvider;
    }

    @MessageMapping("/conversations/{conversationId}/send")
    public void handleSendMessage(
            @DestinationVariable UUID conversationId,
            @Payload SendMessageRequest payload,
            Principal principal
    ) {
        UUID senderId = resolvePrincipalUuid(principal);
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkMessageSend(senderId.toString());
        }
        messagingService.sendMessage(conversationId, senderId, payload);
    }

    @MessageMapping("/conversations/{conversationId}/typing")
    public void handleTyping(
            @DestinationVariable UUID conversationId,
            @Payload TypingEventDto payload,
            Principal principal
    ) {
        UUID senderId = resolvePrincipalUuid(principal);
        boolean isTyping = payload != null && payload.isTyping();
        messagingService.publishTypingIndicator(conversationId, senderId, isTyping);
    }

    private static UUID resolvePrincipalUuid(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new AccessDeniedException("WebSocket authentication is required.");
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            throw new AccessDeniedException("Invalid WebSocket principal.");
        }
    }
}
