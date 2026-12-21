package co.za.kasihub.Controller;

import co.za.kasihub.Config.SecurityConfig;
import co.za.kasihub.DTO.DrivingRouteDto;
import co.za.kasihub.DTO.LocationSuggestionDto;
import co.za.kasihub.Exception.GeocodingUnavailableException;
import co.za.kasihub.Exception.GlobalExceptionHandler;
import co.za.kasihub.Exception.RoutingUnavailableException;
import co.za.kasihub.Service.ILocationService;
import co.za.kasihub.Service.IRoutingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = LocationController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class LocationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ILocationService locationService;

    @MockitoBean
    private IRoutingService routingService;

    @Test
    void searchLocations_isPublicAndReturnsStreetSuggestions() throws Exception {
        LocationSuggestionDto suggestion = LocationSuggestionDto.builder()
                .placeId("101")
                .streetAddress("Vilakazi Street")
                .areaContext("Orlando West, Soweto, Gauteng")
                .formattedAddress("Vilakazi Street, Orlando West, Soweto, Gauteng")
                .suburb("Orlando West")
                .city("Soweto")
                .province("Gauteng")
                .latitude(-26.2389)
                .longitude(27.9087)
                .build();

        when(locationService.searchLocations("Vilakazi", 6)).thenReturn(List.of(suggestion));

        mockMvc.perform(get("/api/v1/locations/search").param("q", "Vilakazi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].streetAddress").value("Vilakazi Street"))
                .andExpect(jsonPath("$[0].areaContext").value("Orlando West, Soweto, Gauteng"))
                .andExpect(jsonPath("$[0].latitude").value(-26.2389))
                .andExpect(jsonPath("$[0].longitude").value(27.9087));
    }

    @Test
    void searchLocations_returns400ForShortQuery() throws Exception {
        when(locationService.searchLocations("a", 6))
                .thenThrow(new IllegalArgumentException("Please enter at least 2 characters"));

        mockMvc.perform(get("/api/v1/locations/search").param("q", "a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void searchLocations_returns503WhenGeocoderUnavailable() throws Exception {
        when(locationService.searchLocations("Rivonia", 6))
                .thenThrow(new GeocodingUnavailableException("Location search is temporarily unavailable.", null));

        mockMvc.perform(get("/api/v1/locations/search").param("q", "Rivonia"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    void getDrivingRoute_returnsDrivingRoutePayload() throws Exception {
        DrivingRouteDto route = DrivingRouteDto.builder()
                .provider("openrouteservice")
                .attribution("© openrouteservice.org by HeiGIT | Map data © OpenStreetMap contributors")
                .distanceMeters(1520.0)
                .durationSeconds(240.0)
                .coordinates(List.of(List.of(-29.8321, 31.0112), List.of(-29.8365, 31.0145)))
                .build();

        when(routingService.calculateDrivingRoute(-29.8321, 31.0112, -29.8365, 31.0145))
                .thenReturn(route);

        mockMvc.perform(get("/api/v1/locations/route")
                        .param("originLat", "-29.8321")
                        .param("originLng", "31.0112")
                        .param("destLat", "-29.8365")
                        .param("destLng", "31.0145"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("openrouteservice"))
                .andExpect(jsonPath("$.distanceMeters").value(1520.0))
                .andExpect(jsonPath("$.durationSeconds").value(240.0))
                .andExpect(jsonPath("$.coordinates[0][0]").value(-29.8321))
                .andExpect(jsonPath("$.coordinates[1][1]").value(31.0145));
    }

    @Test
    void getDrivingRoute_returnsStructuredFallbackErrorOnTimeoutOrRateLimit() throws Exception {
        when(routingService.calculateDrivingRoute(-29.8321, 31.0112, -29.8365, 31.0145))
                .thenThrow(new RoutingUnavailableException(
                        "TIMEOUT",
                        HttpStatus.GATEWAY_TIMEOUT,
                        "Driving route request timed out."
                ));

        mockMvc.perform(get("/api/v1/locations/route")
                        .param("originLat", "-29.8321")
                        .param("originLng", "31.0112")
                        .param("destLat", "-29.8365")
                        .param("destLng", "31.0145"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504))
                .andExpect(jsonPath("$.fieldErrors.reason").value("TIMEOUT"));
    }
}
