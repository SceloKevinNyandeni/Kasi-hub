package co.za.kasihub.Exception;

public class GeocodingUnavailableException extends RuntimeException {
    public GeocodingUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
