package co.za.kasihub.messaging.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TypingEventDto {
    private UUID conversationId;
    private UUID senderId;
    private String senderName;
    private boolean typing;
}
