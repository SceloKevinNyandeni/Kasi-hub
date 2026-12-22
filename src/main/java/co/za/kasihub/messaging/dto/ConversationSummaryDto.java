package co.za.kasihub.messaging.dto;

import co.za.kasihub.messaging.ConversationStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ConversationSummaryDto {
    private UUID id;
    private ConversationStatus status;
    private ParticipantDto otherParticipant;
    private ParticipantDto customer;
    private ParticipantDto serviceProvider;
    private ListingContextDto listing;
    private String lastMessagePreview;
    private UUID lastMessageSenderId;
    private Instant lastMessageAt;
    private Instant createdAt;
    private long unreadCount;
    private boolean viewerIsProvider;
}
