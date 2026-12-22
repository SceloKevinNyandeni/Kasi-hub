package co.za.kasihub.messaging.dto;

import co.za.kasihub.messaging.Message;
import co.za.kasihub.messaging.MessageReceipt;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class MessageDto {
    private UUID id;
    private UUID conversationId;
    private UUID senderId;
    private String senderName;
    private String senderAvatarId;
    private String clientMessageId;
    private String content;
    private Instant createdAt;
    private Instant editedAt;
    private Instant deliveredAt;
    private Instant readAt;
    /**
     * One of: SENT, DELIVERED, READ.
     */
    private String status;

    public static MessageDto fromEntity(Message message, MessageReceipt receipt) {
        Instant deliveredAt = receipt != null ? receipt.getDeliveredAt() : null;
        Instant readAt = receipt != null ? receipt.getReadAt() : null;
        String status = readAt != null ? "READ" : (deliveredAt != null ? "DELIVERED" : "SENT");
        return MessageDto.builder()
                .id(message.getId())
                .conversationId(message.getConversation().getId())
                .senderId(message.getSender().getUserId())
                .senderName(message.getSender().getFullName())
                .senderAvatarId(message.getSender().getAvatarId())
                .clientMessageId(message.getClientMessageId())
                .content(message.getContent())
                .createdAt(message.getCreatedAt())
                .editedAt(message.getEditedAt())
                .deliveredAt(deliveredAt)
                .readAt(readAt)
                .status(status)
                .build();
    }
}
