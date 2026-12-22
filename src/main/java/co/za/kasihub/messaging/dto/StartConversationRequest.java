package co.za.kasihub.messaging.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
public class StartConversationRequest {

    @NotNull(message = "Listing ID is required.")
    private UUID listingId;
}
