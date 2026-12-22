package co.za.kasihub.messaging.dto;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.messaging.Conversation;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class ListingContextDto {
    private UUID listingId;
    private String title;
    private String category;
    private String categoryDisplayName;
    private Long priceCents;
    private String addressText;
    private boolean active;
    private boolean removed;

    public static ListingContextDto fromConversation(Conversation conversation) {
        Listing listing = conversation.getListing();
        if (listing != null) {
            return ListingContextDto.builder()
                    .listingId(listing.getId())
                    .title(listing.getTitle())
                    .category(listing.getCategory() != null ? listing.getCategory().name() : null)
                    .categoryDisplayName(listing.getCategory() != null ? listing.getCategory().getDisplayName() : null)
                    .priceCents(listing.getPriceCents())
                    .addressText(listing.getAddressText())
                    .active(listing.isActive())
                    .removed(false)
                    .build();
        }
        String snapshotCat = conversation.getListingCategorySnapshot();
        String displayCat = snapshotCat;
        if (snapshotCat != null) {
            try {
                displayCat = Category.valueOf(snapshotCat).getDisplayName();
            } catch (IllegalArgumentException ignored) {
                displayCat = snapshotCat;
            }
        }
        return ListingContextDto.builder()
                .listingId(null)
                .title(conversation.getListingTitleSnapshot())
                .category(snapshotCat)
                .categoryDisplayName(displayCat)
                .priceCents(null)
                .addressText(null)
                .active(false)
                .removed(true)
                .build();
    }
}
