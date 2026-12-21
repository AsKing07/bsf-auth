package fr.bsf.auth.api;

import org.springframework.http.HttpStatus;

/** Erreur métier ou de validation, traduite en {@link ApiError} par {@link ApiExceptionHandler}. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
