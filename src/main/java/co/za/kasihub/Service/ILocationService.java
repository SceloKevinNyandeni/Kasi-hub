package co.za.kasihub.Service;

import co.za.kasihub.DTO.LocationSuggestionDto;

import java.util.List;

public interface ILocationService {
    List<LocationSuggestionDto> searchLocations(String query, int limit);
    LocationSuggestionDto reverseGeocode(double latitude, double longitude);
}
