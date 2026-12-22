package co.za.kasihub.DTO;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class LocationSuggestionDto {
    private String placeId;
    private String streetAddress;
    private String areaContext;
    private String formattedAddress;
    private String suburb;
    private String city;
    private String province;
    private String country;
    private String postalCode;
    private boolean hasStreetAddress;
    private Double latitude;
    private Double longitude;
}
