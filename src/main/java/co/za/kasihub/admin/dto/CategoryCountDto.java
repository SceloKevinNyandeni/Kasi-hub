package co.za.kasihub.admin.dto;

public record CategoryCountDto(
        String category,
        String displayName,
        long activeListings
) {
}
