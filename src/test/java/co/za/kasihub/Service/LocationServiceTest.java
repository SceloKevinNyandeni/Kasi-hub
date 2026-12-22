package co.za.kasihub.Service;

import co.za.kasihub.DTO.LocationSuggestionDto;
import co.za.kasihub.Service.implementation.LocationService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class LocationServiceTest {

    private HttpServer server;
    private LocationService locationService;
    private final List<String> receivedRawQueries = new CopyOnWriteArrayList<>();
    private final List<String> decodedQueries = new CopyOnWriteArrayList<>();
    private final List<String> reverseRequests = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        receivedRawQueries.clear();
        decodedQueries.clear();
        reverseRequests.clear();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            receivedRawQueries.add(rawQuery);

            String qParam = "";
            if (rawQuery != null) {
                for (String pair : rawQuery.split("&")) {
                    if (pair.startsWith("q=")) {
                        qParam = URLDecoder.decode(pair.substring(2), StandardCharsets.UTF_8);
                    }
                }
            }
            decodedQueries.add(qParam);

            String responseJson;
            if ("Nontebe Road, Kwamashu".equalsIgnoreCase(qParam)
                    || "106 Nontebe Road, Kwamashu, 4360".equalsIgnoreCase(qParam) && receivedRawQueries.size() == -1) {
                responseJson = """
                        [
                          {
                            "place_id": 36044398,
                            "lat": "-29.7594072",
                            "lon": "30.9865834",
                            "name": "Nontebe Road",
                            "display_name": "Nontebe Road, KwaMashu, KwaZulu-Natal, South Africa",
                            "address": {
                              "road": "Nontebe Road",
                              "town": "KwaMashu",
                              "state": "KwaZulu-Natal",
                              "postcode": "4028"
                            }
                          }
                        ]
                        """;
            } else if ("106 Nontebe Road, Kwamashu, 4360".equalsIgnoreCase(qParam)
                    && rawQuery != null && !rawQuery.contains("%2520")) {
                // Simulate Nominatim returning empty for an unmapped house number + mismatched postcode
                responseJson = "[]";
            } else if ("Vilakazi Street, Soweto".equalsIgnoreCase(qParam)) {
                responseJson = """
                        [
                          {
                            "place_id": 9991,
                            "lat": "-26.2389",
                            "lon": "27.9088",
                            "name": "Vilakazi Street",
                            "address": {
                              "road": "Vilakazi Street",
                              "suburb": "Orlando West",
                              "city": "Soweto",
                              "state": "Gauteng"
                            }
                          }
                        ]
                        """;
            } else {
                responseJson = "[]";
            }

            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/reverse", exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            reverseRequests.add(rawQuery);

            String responseJson;
            if (rawQuery != null && rawQuery.contains("lat=-29.8321")) {
                responseJson = """
                        {
                          "place_id": 88001,
                          "lat": "-29.832100",
                          "lon": "31.011200",
                          "display_name": "Florida Road, Morningside, Durban, KwaZulu-Natal, South Africa",
                          "address": {
                            "road": "Florida Road",
                            "suburb": "Morningside",
                            "city": "Durban",
                            "state": "KwaZulu-Natal",
                            "country": "South Africa",
                            "postcode": "4001"
                          }
                        }
                        """;
            } else {
                // Simulate South African informal settlement / township area with no mapped street
                responseJson = """
                        {
                          "place_id": 88002,
                          "lat": "-34.037800",
                          "lon": "18.677700",
                          "display_name": "Khayelitsha, Cape Town, Western Cape, South Africa",
                          "address": {
                            "suburb": "Khayelitsha",
                            "city": "Cape Town",
                            "state": "Western Cape",
                            "country": "South Africa"
                          }
                        }
                        """;
            }

            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        locationService = new LocationService(baseUrl, "KasiHubTest/1.0", "za");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void searchLocations_doesNotDoubleEncodeSpacesAndResolvesMultiWordStreetAddress() {
        List<LocationSuggestionDto> results = locationService.searchLocations("Vilakazi Street, Soweto", 6);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getStreetAddress()).isEqualTo("Vilakazi Street");
        assertThat(receivedRawQueries).allSatisfy(raw -> assertThat(raw).doesNotContain("%2520"));
        assertThat(decodedQueries).containsExactly("Vilakazi Street, Soweto");
    }

    @Test
    void searchLocations_fallsBackFromHouseNumberAndPostalCodeToStreetAndSuburb() {
        List<LocationSuggestionDto> results =
                locationService.searchLocations("106 Nontebe Road, Kwamashu, 4360", 6);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).getStreetAddress()).isEqualTo("Nontebe Road");
        assertThat(results.get(0).getCity()).isEqualTo("KwaMashu");
        assertThat(results.get(0).getLatitude()).isEqualTo(-29.7594072);
        assertThat(results.get(0).getLongitude()).isEqualTo(30.9865834);

        // Verify exact progression without any double-encoding
        assertThat(receivedRawQueries).allSatisfy(raw -> assertThat(raw).doesNotContain("%2520"));
        assertThat(decodedQueries).containsExactly(
                "106 Nontebe Road, Kwamashu, 4360",
                "106 Nontebe Road, Kwamashu",
                "Nontebe Road, Kwamashu"
        );
    }

    @Test
    void reverseGeocode_resolvesFullSouthAfricanAddressAndCachesRoundedGrid() {
        LocationSuggestionDto first = locationService.reverseGeocode(-29.832101, 31.011202);
        LocationSuggestionDto second = locationService.reverseGeocode(-29.832104, 31.011204);

        assertThat(first.isHasStreetAddress()).isTrue();
        assertThat(first.getStreetAddress()).isEqualTo("Florida Road");
        assertThat(first.getSuburb()).isEqualTo("Morningside");
        assertThat(first.getCity()).isEqualTo("Durban");
        assertThat(first.getProvince()).isEqualTo("KwaZulu-Natal");
        assertThat(first.getCountry()).isEqualTo("South Africa");
        assertThat(first.getFormattedAddress()).contains("Florida Road, Morningside, Durban, KwaZulu-Natal, South Africa");
        assertThat(first.getLatitude()).isEqualTo(-29.832101);
        assertThat(first.getLongitude()).isEqualTo(31.011202);

        // Cache hit on same 4-decimal grid preserves exact caller coordinates without another HTTP call
        assertThat(reverseRequests).hasSize(1);
        assertThat(second.getLatitude()).isEqualTo(-29.832104);
        assertThat(second.getLongitude()).isEqualTo(31.011204);
    }

    @Test
    void reverseGeocode_handlesTownshipWithoutStreetNameWithoutFabricatingStreet() {
        LocationSuggestionDto result = locationService.reverseGeocode(-34.0378, 18.6777);

        assertThat(result.isHasStreetAddress()).isFalse();
        assertThat(result.getSuburb()).isEqualTo("Khayelitsha");
        assertThat(result.getCity()).isEqualTo("Cape Town");
        assertThat(result.getProvince()).isEqualTo("Western Cape");
        assertThat(result.getCountry()).isEqualTo("South Africa");
        assertThat(result.getLatitude()).isEqualTo(-34.0378);
        assertThat(result.getLongitude()).isEqualTo(18.6777);
    }
}
