package co.za.kasihub.messaging.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class PagedConversationsResponseDto {
    private List<ConversationSummaryDto> conversations;
    private int page;
    private int size;
    private long totalElements;
    private boolean hasMore;
}
