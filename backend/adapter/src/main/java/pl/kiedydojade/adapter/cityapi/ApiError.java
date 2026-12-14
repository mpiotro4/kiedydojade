package pl.kiedydojade.adapter.cityapi;

/** The city API answered with an error or something we cannot read. */
public class ApiError extends RuntimeException {
    public ApiError(String message) {
        super(message);
    }

    public ApiError(String message, Throwable cause) {
        super(message, cause);
    }
}
