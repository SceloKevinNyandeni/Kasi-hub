package co.za.kasihub.DTO;

import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.User;
import lombok.Builder;
import lombok.Getter;
import org.hibernate.Hibernate;
import org.locationtech.jts.geom.Point;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ListingResponseDto {

    private UUID id;
    private UUID providerId;
    private String providerName;
    private Category category;
    private String title;
    private String description;
    private Long priceCents;
    private String whatsappNumber;
    private String whatsappUrl;
    private Double latitude;
    private Double longitude;
    private Double distanceMeters;
    private String addressText;
    private Integer capacity;
    private boolean active;
    private Instant createdAt;

    public static ListingResponseDto fromEntity(Listing listing, String whatsappUrl) {
        return fromEntity(listing, whatsappUrl, null);
    }

    public static ListingResponseDto fromEntity(Listing listing, String whatsappUrl, Double distanceMeters) {
        User provider = listing.getProvider();
        UUID providerId = provider != null ? provider.getUserId() : null;
        String providerName = (provider != null && Hibernate.isInitialized(provider))
                ? provider.getFullName()
                : null;

        Point location = listing.getLocation();
        Double latitude = location != null ? location.getY() : null;
        Double longitude = location != null ? location.getX() : null;

        return ListingResponseDto.builder()
                .id(listing.getId())
                .providerId(providerId)
                .providerName(providerName)
                .category(listing.getCategory())
                .title(listing.getTitle())
                .description(listing.getDescription())
                .priceCents(listing.getPriceCents())
                .whatsappNumber(listing.getWhatsappNumber())
                .whatsappUrl(whatsappUrl)
                .latitude(latitude)
                .longitude(longitude)
                .distanceMeters(distanceMeters)
                .addressText(listing.getAddressText())
                .capacity(listing.getCapacity())
                .active(listing.isActive())
                .createdAt(listing.getCreatedAt())
                .build();
    }
}
