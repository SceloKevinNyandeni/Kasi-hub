package co.za.kasihub.messaging.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ReceiptEventDto {
    private UUID conversationId;
    private UUID actorUserId;
    /**
     * DELIVERED or READ.
     */
    private String receiptType;
    private Instant timestamp;
}
