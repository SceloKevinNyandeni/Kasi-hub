package co.za.kasihub.Service;

import co.za.kasihub.DTO.DrivingRouteDto;
import co.za.kasihub.Exception.RoutingUnavailableException;
import co.za.kasihub.Service.implementation.RoutingService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RoutingServiceTest {

    @Test
    void calculateDrivingRoute_parsesOpenRouteServiceGeoJsonAndConvertsLngLatToLatLng() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String orsJson = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "properties": {
                        "summary": {
                          "distance": 1842.4,
                          "duration": 265.2
                        }
                      },
                      "geometry": {
                        "type": "LineString",
                        "coordinates": [
                          [31.0112, -29.8321],
                          [31.0120, -29.8340],
                          [31.0145, -29.8365]
                        ]
                      }
                    }
                  ]
                }
                """;

        server.expect(requestTo("https://api.openrouteservice.org/v2/directions/driving-car/geojson"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "test-ors-secret"))
                .andRespond(withSuccess(orsJson, MediaType.APPLICATION_JSON));

        RoutingService service = new RoutingService(
                builder.build(),
                "openrouteservice",
                "https://api.openrouteservice.org",
                "test-ors-secret"
        );

        DrivingRouteDto route = service.calculateDrivingRoute(-29.8321, 31.0112, -29.8365, 31.0145);

        server.verify();
        assertThat(route.getProvider()).isEqualTo("openrouteservice");
        assertThat(route.getAttribution()).contains("openrouteservice.org").contains("OpenStreetMap");
        assertThat(route.getDistanceMeters()).isEqualTo(1842.4);
        assertThat(route.getDurationSeconds()).isEqualTo(265.2);
        assertThat(route.getCoordinates()).containsExactly(
                List.of(-29.8321, 31.0112),
                List.of(-29.8340, 31.0120),
                List.of(-29.8365, 31.0145)
        );
    }

    @Test
    void calculateDrivingRoute_mapsRateLimitNoRouteAndTimeoutCleanly() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.openrouteservice.org/v2/directions/driving-car/geojson"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo("https://api.openrouteservice.org/v2/directions/driving-car/geojson"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo("https://api.openrouteservice.org/v2/directions/driving-car/geojson"))
                .andRespond(request -> {
                    throw new ResourceAccessException("Read timed out", new SocketTimeoutException("timed out"));
                });

        RoutingService service = new RoutingService(
                builder.build(),
                "openrouteservice",
                "https://api.openrouteservice.org",
                "test-ors-secret"
        );

        assertThatThrownBy(() -> service.calculateDrivingRoute(-29.83, 31.01, -29.84, 31.02))
                .isInstanceOf(RoutingUnavailableException.class)
                .satisfies(ex -> {
                    RoutingUnavailableException rue = (RoutingUnavailableException) ex;
                    assertThat(rue.getReason()).isEqualTo("RATE_LIMITED");
                    assertThat(rue.getHttpStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                });

        assertThatThrownBy(() -> service.calculateDrivingRoute(-29.83, 31.01, -29.84, 31.02))
                .isInstanceOf(RoutingUnavailableException.class)
                .satisfies(ex -> {
                    RoutingUnavailableException rue = (RoutingUnavailableException) ex;
                    assertThat(rue.getReason()).isEqualTo("NO_ROUTE");
                    assertThat(rue.getHttpStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                });

        assertThatThrownBy(() -> service.calculateDrivingRoute(-29.83, 31.01, -29.84, 31.02))
                .isInstanceOf(RoutingUnavailableException.class)
                .satisfies(ex -> {
                    RoutingUnavailableException rue = (RoutingUnavailableException) ex;
                    assertThat(rue.getReason()).isEqualTo("TIMEOUT");
                    assertThat(rue.getHttpStatus()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
                });

        server.verify();
    }

    @Test
    void calculateDrivingRoute_rejectsMissingApiKeyPublicDemoHostAndInvalidCoordinates() {
        RoutingService unconfigured = new RoutingService(
                RestClient.builder().build(),
                "openrouteservice",
                "https://api.openrouteservice.org",
                ""
        );
        assertThatThrownBy(() -> unconfigured.calculateDrivingRoute(-29.83, 31.01, -29.84, 31.02))
                .isInstanceOf(RoutingUnavailableException.class)
                .extracting("reason")
                .isEqualTo("UNCONFIGURED");

        RoutingService demoServer = new RoutingService(
                RestClient.builder().build(),
                "openrouteservice",
                "https://router.project-osrm.org",
                "some-key"
        );
        assertThatThrownBy(() -> demoServer.calculateDrivingRoute(-29.83, 31.01, -29.84, 31.02))
                .isInstanceOf(RoutingUnavailableException.class)
                .extracting("reason")
                .isEqualTo("UNCONFIGURED");

        assertThatThrownBy(() -> unconfigured.calculateDrivingRoute(0.0, 0.0, -29.84, 31.02))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> unconfigured.calculateDrivingRoute(-95.0, 31.01, -29.84, 31.02))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
