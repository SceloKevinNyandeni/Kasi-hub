package co.za.kasihub.Service;

import co.za.kasihub.DTO.DrivingRouteDto;

public interface IRoutingService {
    DrivingRouteDto calculateDrivingRoute(double originLat, double originLng, double destLat, double destLng);
}
