package de.tum.cit.aet.artemis.programming.exception;

import java.io.Serial;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The repository of a participation or an exercise does not exist on the server, for example because it was never created or was deleted. Callers that
 * catch {@link GitException} keep handling it; a request that it reaches is answered with 404 instead of an error of the server.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class MissingRepositoryException extends GitException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MissingRepositoryException(String message) {
        super(message);
    }
}
