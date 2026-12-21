package co.za.kasihub.DTO;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class DrivingRouteDto {
    private String provider;
    private String attribution;
    private double distanceMeters;
    private double durationSeconds;
    /**
     * Ordered route polyline coordinates formatted as [latitude, longitude] pairs for Leaflet.
     */
    private List<List<Double>> coordinates;
}
