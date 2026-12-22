package co.za.kasihub.messaging.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class PagedMessagesResponseDto {
    private List<MessageDto> messages;
    private int page;
    private int size;
    private long totalElements;
    private boolean hasMore;
}
