package co.za.kasihub.messaging.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SendMessageRequest {

    @NotBlank(message = "Message content cannot be blank.")
    @Size(max = 2000, message = "Message must not exceed 2000 characters.")
    private String content;

    @Size(max = 64, message = "Client message ID must not exceed 64 characters.")
    private String clientMessageId;
}
