package co.za.kasihub.messaging;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Config.SecurityConfig;
import co.za.kasihub.Domain.Role;
import co.za.kasihub.Exception.GlobalExceptionHandler;
import co.za.kasihub.Service.IListingService;
import co.za.kasihub.messaging.dto.ConversationSummaryDto;
import co.za.kasihub.messaging.dto.ListingContextDto;
import co.za.kasihub.messaging.dto.MessageDto;
import co.za.kasihub.messaging.dto.PagedConversationsResponseDto;
import co.za.kasihub.messaging.dto.ParticipantDto;
import co.za.kasihub.messaging.dto.SendMessageRequest;
import co.za.kasihub.messaging.dto.UnreadCountDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = MessagingController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, ApiRateLimiter.class})
class MessagingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApiRateLimiter apiRateLimiter;

    @MockitoBean
    private IMessagingService messagingService;

    @MockitoBean
    private IListingService listingService;

    private UUID actorId;
    private UUID providerId;
    private UUID conversationId;
    private UUID listingId;

    @BeforeEach
    void setUp() {
        apiRateLimiter.clearAll();
        actorId = UUID.randomUUID();
        providerId = UUID.randomUUID();
        conversationId = UUID.randomUUID();
        listingId = UUID.randomUUID();
    }

    @Test
    void unauthenticatedRequests_areRejected() throws Exception {
        mockMvc.perform(get("/api/v1/messages/conversations"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/messages/conversations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":\"" + listingId + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "11111111-1111-1111-1111-111111111111", roles = "USER")
    void inboxAndSendMessage_enforcePrivacyValidationAndRateLimit() throws Exception {
        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(actorId);

        ConversationSummaryDto summary = ConversationSummaryDto.builder()
                .id(conversationId)
                .status(ConversationStatus.ACTIVE)
                .otherParticipant(ParticipantDto.builder()
                        .userId(providerId)
                        .fullName("Naledi Transport")
                        .role(Role.SERVICE_PROVIDER)
                        .build())
                .listing(ListingContextDto.builder()
                        .listingId(listingId)
                        .title("Morning School Run")
                        .category("SCHOOL_TRANSPORT")
                        .categoryDisplayName("School Transport")
                        .active(true)
                        .removed(false)
                        .build())
                .lastMessagePreview("See you at 06:30")
                .unreadCount(1)
                .viewerIsProvider(false)
                .build();

        when(messagingService.getInboxConversations(actorId, null, 0, 20))
                .thenReturn(PagedConversationsResponseDto.builder()
                        .conversations(List.of(summary))
                        .page(0)
                        .size(20)
                        .totalElements(1)
                        .hasMore(false)
                        .build());

        // Privacy: email & phoneNumber must never appear in conversation payloads
        mockMvc.perform(get("/api/v1/messages/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].id").value(conversationId.toString()))
                .andExpect(jsonPath("$.conversations[0].otherParticipant.fullName").value("Naledi Transport"))
                .andExpect(content().string(not(containsString("email"))))
                .andExpect(content().string(not(containsString("phoneNumber"))));

        // Validation: blank message rejected with 400
        mockMvc.perform(post("/api/v1/messages/conversations/{id}/messages", conversationId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.content").exists());

        // Validation: oversized (>2000 chars) rejected with 400
        String oversized = "a".repeat(2001);
        mockMvc.perform(post("/api/v1/messages/conversations/{id}/messages", conversationId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + oversized + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.content").exists());

        // Valid send returns 201 Created and enforces per-user rate limit
        MessageDto created = MessageDto.builder()
                .id(UUID.randomUUID())
                .conversationId(conversationId)
                .senderId(actorId)
                .senderName("Sipho")
                .content("Hello")
                .createdAt(Instant.now())
                .status("SENT")
                .build();
        when(messagingService.sendMessage(eq(conversationId), eq(actorId), any(SendMessageRequest.class)))
                .thenReturn(created);

        for (int i = 0; i < ApiRateLimiter.MAX_MESSAGE_SEND_PER_USER; i++) {
            mockMvc.perform(post("/api/v1/messages/conversations/{id}/messages", conversationId)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content\":\"Hello\"}"))
                    .andExpect(status().isCreated());
        }

        // Next request exceeds rate limit -> 429 Too Many Requests
        mockMvc.perform(post("/api/v1/messages/conversations/{id}/messages", conversationId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Hello again\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    @WithMockUser(username = "22222222-2222-2222-2222-222222222222", roles = "USER")
    void unauthorizedParticipant_receivesForbidden() throws Exception {
        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(actorId);
        when(messagingService.getConversation(conversationId, actorId))
                .thenThrow(new AccessDeniedException("You do not have permission to access this conversation."));

        mockMvc.perform(get("/api/v1/messages/conversations/{id}", conversationId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        when(messagingService.getUnreadCount(actorId)).thenReturn(new UnreadCountDto(3));
        mockMvc.perform(get("/api/v1/messages/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(3));
    }
}
