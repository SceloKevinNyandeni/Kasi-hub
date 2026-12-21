package co.za.kasihub.Exception;

import org.springframework.http.HttpStatus;

public class RoutingUnavailableException extends RuntimeException {

    private final String reason;
    private final HttpStatus httpStatus;

    public RoutingUnavailableException(String reason, HttpStatus httpStatus, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.httpStatus = httpStatus;
    }

    public RoutingUnavailableException(String reason, HttpStatus httpStatus, String message) {
        this(reason, httpStatus, message, null);
    }

    public String getReason() {
        return reason;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
