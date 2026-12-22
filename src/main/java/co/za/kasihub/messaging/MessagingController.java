package co.za.kasihub.messaging;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Service.IListingService;
import co.za.kasihub.messaging.dto.ConversationSummaryDto;
import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.PagedConversationsResponseDto;
import co.za.kasihub.messaging.dto.PagedMessagesResponseDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import co.za.kasihub.messaging.dto.StartConversationRequest;
import co.za.kasihub.messaging.dto.UnreadCountDto;
import co.za.kasihub.messaging.dto.UpdateConversationStatusRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/messages")
public class MessagingController {

    private final IMessagingService messagingService;
    private final IListingService listingService;
    private final ObjectProvider<ApiRateLimiter> apiRateLimiterProvider;

    public MessagingController(
            IMessagingService messagingService,
            IListingService listingService,
            ObjectProvider<ApiRateLimiter> apiRateLimiterProvider
    ) {
        this.messagingService = messagingService;
        this.listingService = listingService;
        this.apiRateLimiterProvider = apiRateLimiterProvider;
    }

    @PostMapping("/conversations")
    public ResponseEntity<ConversationSummaryDto> startOrGetConversation(
            @Valid @RequestBody StartConversationRequest request,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        ConversationSummaryDto summary = messagingService.startOrGetConversation(actorId, request.getListingId());
        return ResponseEntity.ok(summary);
    }

    @GetMapping("/conversations")
    public ResponseEntity<PagedConversationsResponseDto> listConversations(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(messagingService.getInboxConversations(actorId, query, page, size));
    }

    @GetMapping("/conversations/{conversationId}")
    public ResponseEntity<ConversationSummaryDto> getConversation(
            @PathVariable UUID conversationId,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(messagingService.getConversation(conversationId, actorId));
    }

    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<PagedMessagesResponseDto> getMessages(
            @PathVariable UUID conversationId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "30") int size,
            @RequestParam(name = "after", required = false) Instant after,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(messagingService.getMessages(conversationId, actorId, page, size, after));
    }

    @PostMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<MessageDto> sendMessage(
            @PathVariable UUID conversationId,
            @Valid @RequestBody SendMessageRequest request,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkMessageSend(actorId.toString());
        }
        MessageDto created = messagingService.sendMessage(conversationId, actorId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/conversations/{conversationId}/delivered")
    public ResponseEntity<Map<String, Integer>> markDelivered(
            @PathVariable UUID conversationId,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        int updated = messagingService.markConversationDelivered(conversationId, actorId);
        return ResponseEntity.ok(Map.of("updated", updated));
    }

    @PostMapping("/conversations/{conversationId}/read")
    public ResponseEntity<Map<String, Integer>> markRead(
            @PathVariable UUID conversationId,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        int updated = messagingService.markConversationRead(conversationId, actorId);
        return ResponseEntity.ok(Map.of("updated", updated));
    }

    @PatchMapping("/conversations/{conversationId}/status")
    public ResponseEntity<ConversationSummaryDto> updateStatus(
            @PathVariable UUID conversationId,
            @Valid @RequestBody UpdateConversationStatusRequest request,
            Authentication auth
    ) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(
                messagingService.updateConversationStatus(conversationId, actorId, request.getStatus())
        );
    }

    @GetMapping("/unread-count")
    public ResponseEntity<UnreadCountDto> getUnreadCount(Authentication auth) {
        UUID actorId = listingService.resolveAuthenticatedUserId(auth);
        return ResponseEntity.ok(messagingService.getUnreadCount(actorId));
    }
}
