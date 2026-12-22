package co.za.kasihub.DTO;

import co.za.kasihub.Domain.Category;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateListingRequest {

    @NotNull(message = "Category is required")
    private Category category;

    @NotBlank(message = "Title is required")
    @Size(max = 150, message = "Title must not exceed 150 characters")
    private String title;

    @Size(max = 2000, message = "Description must not exceed 2000 characters")
    private String description;

    @Min(value = 0, message = "Price in cents must be zero or positive")
    private Long priceCents;

    @NotBlank(message = "WhatsApp number is required")
    @Pattern(
            regexp = "^\\+?[0-9\\s\\-()]{7,20}$",
            message = "WhatsApp number must be a valid phone number (7 to 20 characters)"
    )
    private String whatsappNumber;

    @NotNull(message = "Latitude is required")
    @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
    @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
    private Double latitude;

    @NotNull(message = "Longitude is required")
    @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
    @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
    private Double longitude;

    @Size(max = 255, message = "Address text must not exceed 255 characters")
    private String addressText;

    @Min(value = 1, message = "Capacity must be at least 1")
    private Integer capacity;
}
