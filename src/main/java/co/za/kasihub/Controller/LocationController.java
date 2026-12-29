package co.za.kasihub.Controller;

import co.za.kasihub.Config.ApiRateLimiter;
import co.za.kasihub.Config.ClientIpResolver;
import co.za.kasihub.DTO.DrivingRouteDto;
import co.za.kasihub.DTO.LocationSuggestionDto;
import co.za.kasihub.Exception.RoutingUnavailableException;
import co.za.kasihub.Service.ILocationService;
import co.za.kasihub.Service.IRoutingService;
import co.za.kasihub.Service.implementation.LocationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/locations")
public class LocationController {

    private final ILocationService locationService;
    private final ObjectProvider<IRoutingService> routingServiceProvider;
    private final ObjectProvider<ApiRateLimiter> apiRateLimiterProvider;
    private final ObjectProvider<ClientIpResolver> clientIpResolverProvider;

    public LocationController(
            ILocationService locationService,
            ObjectProvider<IRoutingService> routingServiceProvider,
            ObjectProvider<ApiRateLimiter> apiRateLimiterProvider,
            ObjectProvider<ClientIpResolver> clientIpResolverProvider
    ) {
        this.locationService = locationService;
        this.routingServiceProvider = routingServiceProvider;
        this.apiRateLimiterProvider = apiRateLimiterProvider;
        this.clientIpResolverProvider = clientIpResolverProvider;
    }

    private String resolveClientIp(HttpServletRequest request) {
        ClientIpResolver resolver = clientIpResolverProvider != null ? clientIpResolverProvider.getIfAvailable() : null;
        return resolver != null ? resolver.resolve(request) : request.getRemoteAddr();
    }

    @GetMapping("/search")
    public ResponseEntity<List<LocationSuggestionDto>> searchLocations(
            @RequestParam("q") String query,
            @RequestParam(name = "limit", required = false, defaultValue = "6") int limit,
            HttpServletRequest httpRequest
    ) {
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkLocationLookup(resolveClientIp(httpRequest));
        }
        int safeLimit = limit <= 0 ? LocationService.DEFAULT_LIMIT : limit;
        return ResponseEntity.ok(locationService.searchLocations(query, safeLimit));
    }

    @GetMapping("/reverse")
    public ResponseEntity<LocationSuggestionDto> reverseGeocode(
            @RequestParam("lat") double lat,
            @RequestParam("lng") double lng,
            HttpServletRequest httpRequest
    ) {
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkLocationLookup(resolveClientIp(httpRequest));
        }
        return ResponseEntity.ok(locationService.reverseGeocode(lat, lng));
    }

    @GetMapping("/route")
    public ResponseEntity<DrivingRouteDto> getDrivingRoute(
            @RequestParam("originLat") double originLat,
            @RequestParam("originLng") double originLng,
            @RequestParam("destLat") double destLat,
            @RequestParam("destLng") double destLng,
            HttpServletRequest httpRequest
    ) {
        ApiRateLimiter rateLimiter = apiRateLimiterProvider.getIfAvailable();
        if (rateLimiter != null) {
            rateLimiter.checkRouteLookup(resolveClientIp(httpRequest));
        }
        IRoutingService routingService = routingServiceProvider.getIfAvailable();
        if (routingService == null) {
            throw new RoutingUnavailableException(
                    "UNCONFIGURED",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Driving route service is not configured."
            );
        }
        return ResponseEntity.ok(
                routingService.calculateDrivingRoute(originLat, originLng, destLat, destLng)
        );
    }
}
