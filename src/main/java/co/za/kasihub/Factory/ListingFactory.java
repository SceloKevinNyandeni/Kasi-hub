package co.za.kasihub.Factory;

import co.za.kasihub.Config.SpatialConfig;
import co.za.kasihub.Domain.Category;
import co.za.kasihub.Domain.Listing;
import co.za.kasihub.Domain.User;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;

import java.time.Instant;

public final class ListingFactory {

    private ListingFactory() {
    }

    public static Listing createListing(
            User provider,
            Category category,
            String title,
            String description,
            Long priceCents,
            String whatsappNumber,
            double latitude,
            double longitude,
            String addressText,
            Integer capacity,
            GeometryFactory geometryFactory
    ) {
        Point location = geometryFactory.createPoint(new Coordinate(longitude, latitude));
        location.setSRID(SpatialConfig.WGS84_SRID);

        Listing listing = new Listing();
        listing.setProvider(provider);
        listing.setCategory(category);
        listing.setTitle(title);
        listing.setDescription(description);
        listing.setPriceCents(priceCents);
        listing.setWhatsappNumber(whatsappNumber);
        listing.setLocation(location);
        listing.setAddressText(addressText);
        listing.setCapacity(capacity);
        listing.setActive(true);
        listing.setCreatedAt(Instant.now());
        return listing;
    }
}
