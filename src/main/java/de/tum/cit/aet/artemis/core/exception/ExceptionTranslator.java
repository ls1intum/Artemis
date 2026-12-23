package de.tum.cit.aet.artemis.core.exception;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotAllowedException;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.globalsearch.exception.WeaviateException;

/**
 * Controller advice to translate the server side exceptions to client-friendly json structures. The error response follows
 * <a href="https://tools.ietf.org/html/rfc9457">RFC 9457 - Problem Details for HTTP APIs</a>
 */
@ControllerAdvice
public class ExceptionTranslator extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ExceptionTranslator.class);

    /** The DTO suffix of a rejected object's class name, which the client is not shown. */
    private static final Pattern DTO_SUFFIX = Pattern.compile("DTO$");

    private static final String FIELD_ERRORS_KEY = "fieldErrors";

    private static final String MESSAGE_KEY = "message";

    private static final String PATH_KEY = "path";

    /**
     * The unique index on {@code jhi_user(email)}, created by
     * {@code src/main/resources/config/liquibase/changelog/20260830233350_changelog.xml}.
     */
    private static final String UNIQUE_USER_EMAIL_INDEX = "jhi_user_email";

    private static final String UNIQUE_TUTORIAL_GROUP_REGISTRATION_INDEX = "uq_tutorial_group_registration_student";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    /**
     * Post-process a ProblemDetail to add the request path and a default message key if not already present.
     */
    private ProblemDetail postProcess(@NonNull ProblemDetail detail, @NonNull NativeWebRequest request) {
        HttpServletRequest servletRequest = request.getNativeRequest(HttpServletRequest.class);
        if (servletRequest != null) {
            detail.setProperty(PATH_KEY, servletRequest.getRequestURI());
        }
        if (detail.getProperties() == null || !detail.getProperties().containsKey(MESSAGE_KEY)) {
            HttpStatusCode statusCode = HttpStatusCode.valueOf(detail.getStatus());
            detail.setProperty(MESSAGE_KEY, "error.http." + statusCode.value());
        }
        return detail;
    }

    /**
     * Override the internal exception handler to ensure all responses from the parent {@link ResponseEntityExceptionHandler}
     * (e.g. for {@link org.springframework.http.converter.HttpMessageNotReadableException}) also include the
     * {@code message} property in the ProblemDetail body.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(@NonNull Exception ex, @Nullable Object body, @NonNull HttpHeaders headers, @NonNull HttpStatusCode statusCode,
            @NonNull WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail detail && request instanceof NativeWebRequest nativeWebRequest) {
            postProcess(detail, nativeWebRequest);
        }
        return response;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex, @NonNull HttpHeaders headers, @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        BindingResult result = ex.getBindingResult();
        List<FieldErrorVM> fieldErrors = result.getFieldErrors().stream()
                .map(f -> new FieldErrorVM(DTO_SUFFIX.matcher(f.getObjectName()).replaceFirst(""), f.getField(), f.getCode())).toList();

        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        detail.setType(ErrorConstants.CONSTRAINT_VIOLATION_TYPE);
        detail.setTitle("Method argument not valid");
        detail.setProperty(MESSAGE_KEY, ErrorConstants.ERR_VALIDATION);
        detail.setProperty(FIELD_ERRORS_KEY, fieldErrors);

        if (request instanceof NativeWebRequest nativeWebRequest) {
            postProcess(detail, nativeWebRequest);
        }

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).headers(headers).body(detail);
    }

    /**
     * Handles {@link EmailAlreadyUsedException} and returns a 400 response with failure alert headers.
     *
     * @param ex      the exception indicating the email is already in use
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleEmailAlreadyUsedException(EmailAlreadyUsedException ex, NativeWebRequest request) {
        EmailAlreadyUsedException problem = new EmailAlreadyUsedException();
        HttpHeaders headers = HeaderUtil.createFailureAlert(applicationName, true, problem.getEntityName(), problem.getErrorKey(), problem.getBody().getTitle());
        ProblemDetail detail = problem.getBody();
        postProcess(detail, request);
        return ResponseEntity.status(problem.getStatusCode()).headers(headers).body(detail);
    }

    /**
     * Turns a violation of a known unique index into the response that index's own check produces.
     * <p>
     * The check in {@code UserCreationService} reads before it writes, so two requests claiming the same address can
     * both pass it and only the second one fails, in the database. Without this the generic handler would answer that
     * loser with a 500 for what is an ordinary, entirely expected conflict the client already knows how to display.
     * The violation can also surface at commit rather than at the {@code save} call, which is the other reason this
     * sits here rather than around any single repository call.
     * <p>
     * Only the indexes named above are translated. Every other integrity violation keeps falling through to
     * {@link #handleGenericException}, because mapping them all to a client error would hide genuine bugs behind a
     * plausible-looking 400.
     *
     * @param ex      the integrity violation the database raised
     * @param request the current web request
     * @return the conflict response of the index that was violated, and the generic response for anything else
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleDataIntegrityViolationException(DataIntegrityViolationException ex, NativeWebRequest request) {
        if (violatesIndex(ex, UNIQUE_USER_EMAIL_INDEX)) {
            // Deliberately without the cause: both databases put the duplicated value in the message they raise, so logging it would write the address of a real account into
            // the log of an entirely ordinary conflict. The classification below is the only thing that needs to read it.
            log.warn("Rejected a user write that would have duplicated an email address");
            return handleEmailAlreadyUsedException(new EmailAlreadyUsedException(), request);
        }
        if (violatesIndex(ex, UNIQUE_TUTORIAL_GROUP_REGISTRATION_INDEX)) {
            // Two requests registering the same student at the same moment both pass the check in TutorialGroupService, and the loser reaches the database. That is an
            // ordinary conflict and the registration the client wanted exists either way, so it must not be answered with a 500.
            log.warn("Rejected a tutorial group registration that would have duplicated an existing one");
            return handleConflictException(
                    new ConflictException("The student is already registered for this tutorial group", "tutorialGroup", "studentAlreadyRegisteredInTutorialGroup"), request);
        }
        return handleGenericException(ex, request);
    }

    /**
     * Whether an integrity violation comes from the given unique index.
     * <p>
     * Read from the constraint name Hibernate extracts, not from the message the driver formats. That message also
     * carries the value that collided, so searching it for the index name says yes to an unrelated constraint whose
     * duplicated value happens to contain that text: a second account registering the login {@code jhi_user_email}
     * makes MySQL report {@code Duplicate entry 'jhi_user_email' for key 'jhi_user.login'}, which is a duplicate login
     * and must not be answered as a duplicate email.
     *
     * @param ex        the integrity violation the database raised
     * @param indexName the unqualified name of the index to look for
     * @return true if the violated index is that index
     */
    private static boolean violatesIndex(DataIntegrityViolationException ex, String indexName) {
        return ExceptionUtils.getThrowableList(ex).stream().filter(ConstraintViolationException.class::isInstance)
                .map(cause -> ((ConstraintViolationException) cause).getConstraintName()).filter(Objects::nonNull).anyMatch(name -> namesIndex(name, indexName));
    }

    /**
     * Whether a constraint name denotes the given index. MySQL qualifies the key with the table it belongs to and
     * PostgreSQL does not, so only the part after the last dot is compared.
     *
     * @param constraintName the name Hibernate extracted from the violation
     * @param indexName      the unqualified name of the index to look for
     * @return true if the constraint name names that index
     */
    private static boolean namesIndex(String constraintName, String indexName) {
        return indexName.equalsIgnoreCase(constraintName.substring(constraintName.lastIndexOf('.') + 1));
    }

    /**
     * Handles {@link UsernameAlreadyUsedException} and returns a 400 response with failure alert headers.
     *
     * @param ex      the exception indicating the username is already in use
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleUsernameAlreadyUsedException(UsernameAlreadyUsedException ex, NativeWebRequest request) {
        LoginAlreadyUsedException problem = new LoginAlreadyUsedException();
        HttpHeaders headers = HeaderUtil.createFailureAlert(applicationName, true, problem.getEntityName(), problem.getErrorKey(), problem.getBody().getTitle());
        ProblemDetail detail = problem.getBody();
        postProcess(detail, request);
        return ResponseEntity.status(problem.getStatusCode()).headers(headers).body(detail);
    }

    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handlePasswordViolatesRequirementsException(PasswordViolatesRequirementsException ex, NativeWebRequest request) {
        ProblemDetail detail = ex.getBody();
        postProcess(detail, request);
        return ResponseEntity.status(ex.getStatusCode()).body(detail);
    }

    /**
     * Handles structured bad-request alerts.
     *
     * @param ex      the exception
     * @param request the request
     * @return the error response
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleBadRequestAlertException(BadRequestAlertException ex, NativeWebRequest request) {
        ProblemDetail detail = ex.getBody();
        postProcess(detail, request);
        if (detail.getProperties() != null && Boolean.TRUE.equals(detail.getProperties().get("skipAlert"))) {
            return ResponseEntity.status(ex.getStatusCode()).body(detail);
        }
        HttpHeaders headers = HeaderUtil.createFailureAlert(applicationName, true, ex.getEntityName(), ex.getErrorKey(), detail.getTitle());
        return ResponseEntity.status(ex.getStatusCode()).headers(headers).body(detail);
    }

    /**
     * Handles {@link ConflictException} and returns a 409 Conflict response.
     *
     * @param ex      the conflict exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details and HTTP 409 status
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleConflictException(ConflictException ex, NativeWebRequest request) {
        ProblemDetail detail = ex.getBody();
        detail.setProperty("X-" + applicationName + "-error", "error." + ex.getErrorKey());
        detail.setProperty("X-" + applicationName + "-params", ex.getEntityName());
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }

    /**
     * Handles concurrent persistence failures.
     *
     * @param ex      the exception
     * @param request the request
     * @return the error response
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleConcurrencyFailure(ConcurrencyFailureException ex, NativeWebRequest request) {
        log.warn("Concurrent modification rejected: {}", ex.getMessage(), ex);
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        detail.setProperty(MESSAGE_KEY, ErrorConstants.ERR_CONCURRENCY_FAILURE);
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }

    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleEntityNotFoundException(EntityNotFoundException ex, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        detail.setProperty(MESSAGE_KEY, ErrorConstants.REQ_404_REASON);
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(detail);
    }

    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleBadRequest(BadRequestException exception, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        detail.setProperty(MESSAGE_KEY, StringUtils.firstNonBlank(exception.getMessage(), ErrorConstants.REQ_400_REASON));
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(detail);
    }

    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleNotAllowedException(NotAllowedException ex, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.METHOD_NOT_ALLOWED);
        detail.setProperty(MESSAGE_KEY, StringUtils.firstNonBlank(ex.getMessage(), "Method not allowed"));
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(detail);
    }

    /**
     * Answers a request whose multipart body or multipart content type cannot be parsed, for example one that names {@code multipart/form-data} without a boundary, with
     * {@code 400 Bad Request}. Requests that exceed the upload limit keep the {@code 413} of the parent class, which handles that subclass.
     *
     * @param ex      the multipart exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ProblemDetail> handleMultipartException(MultipartException ex, NativeWebRequest request) {
        log.warn("Malformed multipart request: {}", ex.getMessage());
        return clientErrorResponse(HttpStatus.BAD_REQUEST, "The multipart request could not be parsed", request);
    }

    /**
     * Answers a request with a media type that cannot be parsed with {@code 415 Unsupported Media Type}.
     *
     * @param ex      the exception of the unparsable media type
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details
     */
    @ExceptionHandler(InvalidMediaTypeException.class)
    public ResponseEntity<ProblemDetail> handleInvalidMediaTypeException(InvalidMediaTypeException ex, NativeWebRequest request) {
        log.warn("Invalid media type in request: {}", ex.getMessage());
        return clientErrorResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The media type of the request is not valid", request);
    }

    /**
     * Answers a request that carries a name which cannot be a file system path, for example one with a NUL character, with {@code 400 Bad Request}.
     *
     * @param ex      the exception of the invalid path
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details
     */
    @ExceptionHandler(InvalidPathException.class)
    public ResponseEntity<ProblemDetail> handleInvalidPathException(InvalidPathException ex, NativeWebRequest request) {
        log.warn("Invalid path in request: {}", ex.getMessage());
        return clientErrorResponse(HttpStatus.BAD_REQUEST, "The request contains an invalid path", request);
    }

    private ResponseEntity<ProblemDetail> clientErrorResponse(HttpStatus status, String detailText, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(status);
        detail.setTitle(status.getReasonPhrase());
        detail.setDetail(detailText);
        detail.setProperty(MESSAGE_KEY, "error.http." + status.value());
        postProcess(detail, request);
        return ResponseEntity.status(status).body(detail);
    }

    /**
     * @param e       a specific exception
     * @param request the request
     * @return the exception wrapped into a http entity
     */
    @ExceptionHandler(IOException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    // taken from https://mtyurt.net/post/spring-how-to-handle-ioexception-broken-pipe.html
    public Object exceptionHandler(IOException e, HttpServletRequest request) {
        if (Strings.CI.contains(ExceptionUtils.getRootCauseMessage(e), "Broken pipe")) {
            log.info("Broken pipe IOException occurred: {}", e.getMessage());
            // socket is closed, cannot return any response
            return null;
        }
        else {
            return new HttpEntity<>(e.getMessage());
        }
    }

    // NoResourceFoundException is handled by the parent ResponseEntityExceptionHandler

    /**
     * Handles {@link RateLimitExceededException} exceptions that occur when a client
     * exceeds the configured rate limit for API requests.
     *
     * <p>
     * This method constructs an HTTP response with status code {@code 429 (Too Many Requests)}.
     * If the thrown exception specifies a retry delay, the response will include a
     * {@code Retry-After} header indicating the number of seconds the client should wait
     * before retrying the request.
     * </p>
     *
     * @param ex the {@link RateLimitExceededException} thrown when the request rate limit is exceeded
     * @return a {@link ResponseEntity} containing a descriptive message ("Too Many Requests"),
     *         optional {@code Retry-After} header, and HTTP status {@code 429 (Too Many Requests)}
     */
    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<String> handle(RateLimitExceededException ex) {
        HttpHeaders headers = new HttpHeaders();
        if (ex.getRetryAfterSeconds() > 0) {
            headers.add("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
        }
        return new ResponseEntity<>("Too Many Requests", headers, HttpStatus.TOO_MANY_REQUESTS);
    }

    /**
     * Handles {@link WeaviateException} and returns a 500 response.
     *
     * @param ex      the Weaviate operation exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details and HTTP 500 status
     */
    @ExceptionHandler
    public ResponseEntity<ProblemDetail> handleWeaviateException(WeaviateException ex, NativeWebRequest request) {
        log.error("Weaviate operation failed: {}", ex.getMessage(), ex);
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        detail.setTitle("Weaviate Error");
        detail.setDetail("An internal error occurred while processing the request");
        detail.setProperty(MESSAGE_KEY, "error.weaviateOperationFailed");
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(detail);
    }

    /**
     * Handles Spring Security access denied exceptions (including {@link org.springframework.security.authorization.AuthorizationDeniedException}
     * from Spring Security 7's method-level authorization) and returns a 403 Forbidden response.
     *
     * @param ex      the access denied exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details and HTTP 403 status
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDeniedException(AccessDeniedException ex, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);
        detail.setTitle("Forbidden");
        detail.setDetail(ex.getMessage());
        detail.setProperty(MESSAGE_KEY, "error.http.403");
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(detail);
    }

    /**
     * Handles {@link PasskeyAuthenticationException} and returns a 403 Forbidden response.
     *
     * @param ex      the passkey authentication exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details and HTTP 403 status
     */
    @ExceptionHandler(PasskeyAuthenticationException.class)
    public ResponseEntity<ProblemDetail> handlePasskeyAuthenticationException(PasskeyAuthenticationException ex, NativeWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);
        detail.setTitle("Forbidden");
        detail.setDetail(ex.getMessage());
        detail.setProperty(MESSAGE_KEY, ex.getErrorKey());
        detail.setProperty("reason", ex.getReason().name());
        postProcess(detail, request);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(detail);
    }

    /**
     * Catch-all handler for any unhandled exceptions that are not covered by more specific handlers.
     * This replaces the generic exception handling previously provided by the Zalando problem-spring-web library.
     * Respects {@link ResponseStatus} annotations on exception classes to determine the HTTP status code.
     *
     * @param ex      the unhandled exception
     * @param request the current web request
     * @return a {@link ResponseEntity} with problem details and the appropriate HTTP status
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGenericException(Exception ex, NativeWebRequest request) {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        ResponseStatus responseStatus = ex.getClass().getAnnotation(ResponseStatus.class);
        if (responseStatus != null) {
            status = responseStatus.value();
        }
        if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
            log.error("Unhandled exception occurred: {}", ex.getMessage(), ex);
        }
        else {
            log.warn("Exception with status {}: {}", status.value(), ex.getMessage());
        }
        ProblemDetail detail = ProblemDetail.forStatus(status);
        detail.setTitle(status.getReasonPhrase());
        // Only include exception message for client errors (4xx); never leak internal details for server errors (5xx)
        if (status.is4xxClientError()) {
            detail.setDetail(ex.getMessage());
        }
        else {
            detail.setDetail("An internal server error occurred");
        }
        detail.setProperty(MESSAGE_KEY, "error.http." + status.value());
        postProcess(detail, request);
        var response = ResponseEntity.status(status);
        if (ex instanceof ServiceUnavailableException unavailable && unavailable.getRetryAfterSeconds() > 0) {
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf(unavailable.getRetryAfterSeconds()));
        }
        return response.body(detail);
    }
}
