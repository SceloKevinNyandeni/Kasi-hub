package co.za.kasihub.Controller;

import co.za.kasihub.Config.SecurityConfig;
import co.za.kasihub.DTO.CategoryResponseDto;
import co.za.kasihub.DTO.ListingResponseDto;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Exception.GlobalExceptionHandler;
import co.za.kasihub.Exception.ResourceNotFoundException;
import co.za.kasihub.Service.IListingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {ListingController.class, CategoryController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class ListingControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IListingService listingService;

    @Test
    void getNearby_isPubliclyAccessibleAndReturnsNearbyListings() throws Exception {
        ListingResponseDto dto = sampleListingDto(UUID.randomUUID(), UUID.randomUUID(), true);
        when(listingService.findNearby(-26.2361, 27.9345, 3000.0, Category.SCHOOL_TRANSPORT))
                .thenReturn(List.of(dto));

        mockMvc.perform(get("/api/v1/listings/nearby")
                        .param("lat", "-26.2361")
                        .param("lng", "27.9345")
                        .param("radiusMeters", "3000")
                        .param("category", "SCHOOL_TRANSPORT"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=15, public"))
                .andExpect(jsonPath("$[0].id").value(dto.getId().toString()))
                .andExpect(jsonPath("$[0].category").value("SCHOOL_TRANSPORT"))
                .andExpect(jsonPath("$[0].whatsappUrl").value(dto.getWhatsappUrl()));
    }

    @Test
    void getNearby_supportsAliasParamsAndDefaultRadius() throws Exception {
        when(listingService.findNearby(-26.2361, 27.9345, 5000.0, Category.BACKROOM))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/v1/listings/nearby")
                        .param("lat", "-26.2361")
                        .param("lng", "27.9345")
                        .param("cat", "BACKROOM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        verify(listingService).findNearby(-26.2361, 27.9345, 5000.0, Category.BACKROOM);
    }

    @Test
    void getById_isPublicAndReturns404WhenNotFound() throws Exception {
        UUID foundId = UUID.randomUUID();
        ListingResponseDto dto = sampleListingDto(foundId, UUID.randomUUID(), true);
        when(listingService.getById(foundId)).thenReturn(dto);

        mockMvc.perform(get("/api/v1/listings/{id}", foundId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(foundId.toString()))
                .andExpect(jsonPath("$.whatsappUrl").exists());

        UUID missingId = UUID.randomUUID();
        when(listingService.getById(missingId)).thenThrow(new ResourceNotFoundException("Listing not found"));

        mockMvc.perform(get("/api/v1/listings/{id}", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void getCategories_isPubliclyAccessible() throws Exception {
        when(listingService.getAllCategorySummaries()).thenReturn(List.of(
                CategoryResponseDto.builder()
                        .category(Category.DRIVING_SCHOOL)
                        .displayName("Driving School")
                        .activeListingCount(3L)
                        .build()
        ));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60, public"))
                .andExpect(jsonPath("$[0].category").value("DRIVING_SCHOOL"))
                .andExpect(jsonPath("$[0].activeListingCount").value(3));
    }

    @Test
    void protectedEndpoints_rejectUnauthenticatedRequests() throws Exception {
        mockMvc.perform(post("/api/v1/listings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/listings/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/listings/{id}/status", UUID.randomUUID()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/listings/my"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "provider@kasihub.co.za", roles = "SERVICE_PROVIDER")
    void createListing_returns201ForValidPayload() throws Exception {
        UUID providerId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        ListingResponseDto created = sampleListingDto(listingId, providerId, true);

        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(providerId);
        when(listingService.createNewListing(any(), eq(providerId))).thenReturn(created);

        String payload = """
                {
                  "category": "SCHOOL_TRANSPORT",
                  "title": "Soweto Scholar Transport",
                  "description": "Door-to-door morning and afternoon pickup",
                  "priceCents": 75000,
                  "whatsappNumber": "0821234567",
                  "latitude": -26.2361,
                  "longitude": 27.9345,
                  "addressText": "Orlando East, Soweto",
                  "capacity": 14
                }
                """;

        mockMvc.perform(post("/api/v1/listings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(listingId.toString()))
                .andExpect(jsonPath("$.providerId").value(providerId.toString()))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @WithMockUser(username = "provider@kasihub.co.za", roles = "SERVICE_PROVIDER")
    void createListing_returns400WithFieldErrorsOnInvalidPayload() throws Exception {
        String invalidPayload = """
                {
                  "category": null,
                  "title": "",
                  "priceCents": -100,
                  "whatsappNumber": "abc",
                  "latitude": 120.0,
                  "longitude": 27.9345
                }
                """;

        mockMvc.perform(post("/api/v1/listings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.category").exists())
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.priceCents").exists())
                .andExpect(jsonPath("$.fieldErrors.whatsappNumber").exists())
                .andExpect(jsonPath("$.fieldErrors.latitude").exists());
    }

    @Test
    @WithMockUser(username = "seeker@kasihub.co.za", roles = "USER")
    void createListing_returns403WhenServiceDeniesNonProvider() throws Exception {
        UUID seekerId = UUID.randomUUID();
        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(seekerId);
        when(listingService.createNewListing(any(), eq(seekerId)))
                .thenThrow(new AccessDeniedException("Only service providers or administrators can create listings"));

        String payload = """
                {
                  "category": "BACKROOM",
                  "title": "Backroom To Rent",
                  "priceCents": 200000,
                  "whatsappNumber": "0821234567",
                  "latitude": -26.25,
                  "longitude": 27.90
                }
                """;

        mockMvc.perform(post("/api/v1/listings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @WithMockUser(username = "provider@kasihub.co.za", roles = "SERVICE_PROVIDER")
    void toggleStatus_acceptsEmptyBodyAndExplicitBody() throws Exception {
        UUID providerId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();

        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(providerId);
        when(listingService.toggleListingStatus(listingId, providerId, null))
                .thenReturn(sampleListingDto(listingId, providerId, false));

        mockMvc.perform(put("/api/v1/listings/{id}/status", listingId).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        when(listingService.toggleListingStatus(listingId, providerId, true))
                .thenReturn(sampleListingDto(listingId, providerId, true));

        mockMvc.perform(put("/api/v1/listings/{id}/status", listingId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @WithMockUser(username = "provider@kasihub.co.za", roles = "SERVICE_PROVIDER")
    void updateListing_returns200ForValidPayload() throws Exception {
        UUID providerId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        ListingResponseDto updated = sampleListingDto(listingId, providerId, true);

        when(listingService.resolveAuthenticatedUserId(any())).thenReturn(providerId);
        when(listingService.updateListing(eq(listingId), any(), eq(providerId))).thenReturn(updated);

        String payload = """
                {
                  "category": "SCHOOL_TRANSPORT",
                  "title": "Soweto Scholar Transport",
                  "description": "Door-to-door morning and afternoon pickup",
                  "priceCents": 75000,
                  "whatsappNumber": "0821234567",
                  "latitude": -26.2361,
                  "longitude": 27.9345,
                  "addressText": "Orlando East, Soweto",
                  "capacity": 14
                }
                """;

        mockMvc.perform(put("/api/v1/listings/{id}", listingId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(listingId.toString()))
                .andExpect(jsonPath("$.title").value("Soweto Scholar Transport"));
    }

    @Test
    void getById_hidesInactiveListingFromAnonymousViewers() throws Exception {
        UUID listingId = UUID.randomUUID();
        UUID providerId = UUID.randomUUID();
        when(listingService.getById(listingId)).thenReturn(sampleListingDto(listingId, providerId, false));

        mockMvc.perform(get("/api/v1/listings/{id}", listingId))
                .andExpect(status().isNotFound());
    }

    private ListingResponseDto sampleListingDto(UUID id, UUID providerId, boolean active) {
        return ListingResponseDto.builder()
                .id(id)
                .providerId(providerId)
                .providerName("Thabo Mokoena")
                .category(Category.SCHOOL_TRANSPORT)
                .title("Soweto Scholar Transport")
                .description("Door-to-door morning and afternoon pickup")
                .priceCents(75000L)
                .whatsappNumber("27821234567")
                .whatsappUrl("https://wa.me/27821234567?text=Hi+I+saw+your+listing+%22Soweto+Scholar+Transport%22+on+Kasi+Hub")
                .latitude(-26.2361)
                .longitude(27.9345)
                .addressText("Orlando East, Soweto")
                .capacity(14)
                .active(active)
                .createdAt(Instant.now())
                .build();
    }
}
