package co.za.kasihub.messaging.dto;

import co.za.kasihub.messaging.ConversationStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateConversationStatusRequest {

    @NotNull(message = "Conversation status is required.")
    private ConversationStatus status;
}
