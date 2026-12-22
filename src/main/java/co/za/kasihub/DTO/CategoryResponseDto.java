package co.za.kasihub.DTO;

import co.za.kasihub.Domain.Category;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class CategoryResponseDto {
    private Category category;
    private String displayName;
    private long activeListingCount;
}
