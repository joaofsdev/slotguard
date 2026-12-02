package com.joaofsdev.scheduling.shared.web;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import com.joaofsdev.scheduling.shared.error.TemporarilyUnavailableException;
import com.joaofsdev.scheduling.shared.error.UnauthenticatedException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The single place where exceptions become HTTP responses. Every error leaves the API as a
 * ProblemDetail (application/problem+json).
 *
 * <p>Extending ResponseEntityExceptionHandler gives ProblemDetail bodies for the errors Spring MVC
 * raises itself (malformed JSON, unsupported media type, missing parameter...).
 *
 * <p>401 and 403 raised by the security filter chain never reach a controller, so they are written
 * by {@code SecurityProblemHandler}, in the same format.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return ProblemDetails.of(HttpStatus.NOT_FOUND, ex.code(), "Resource not found", ex.getMessage());
    }

    @ExceptionHandler(UnauthenticatedException.class)
    ProblemDetail handleUnauthenticated(UnauthenticatedException ex) {
        return ProblemDetails.of(HttpStatus.UNAUTHORIZED, ex.code(), "Unauthorized", ex.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    ProblemDetail handleBusinessRule(BusinessRuleException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_ENTITY, ex.code(), "Business rule violated", ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail handleConflict(ConflictException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.code(), "Conflict", ex.getMessage());
    }

    /**
     * 503 with Retry-After (in seconds): the same request should work when sent again a little later,
     * e.g. after a database lock wait timed out.
     */
    @ExceptionHandler(TemporarilyUnavailableException.class)
    ResponseEntity<ProblemDetail> handleTemporarilyUnavailable(TemporarilyUnavailableException ex) {
        log.warn("Temporarily unavailable: {} ({})", ex.getMessage(), ex.getCause() == null ? "" : ex.getCause().getMessage());
        ProblemDetail problem = ProblemDetails.of(HttpStatus.SERVICE_UNAVAILABLE, ex.code(), "Temporarily unavailable",
                ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, ex.retryAfter().toSeconds())))
                .body(problem);
    }

    /**
     * Safety net: a database constraint rejected the write and no adapter translated it into a
     * domain exception. The constraint protected the data, so this is a conflict, not a server bug.
     * Constraint details are logged, not returned, so the schema does not leak to clients.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Untranslated data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return ProblemDetails.of(HttpStatus.CONFLICT, "data-conflict", "Conflict",
                "The request conflicts with the current state of the data");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return ProblemDetails.of(HttpStatus.FORBIDDEN, "forbidden", "Forbidden",
                "You are not allowed to perform this operation");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return ProblemDetails.of(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal server error",
                "An unexpected error occurred");
    }

    /** Bean Validation failures: 400 with one entry per invalid field. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> Map.of(
                        "field", error.getField(),
                        "message", String.valueOf(error.getDefaultMessage())))
                .toList();
        ProblemDetail problem = ProblemDetails.of(HttpStatus.BAD_REQUEST, "validation-error", "Invalid request",
                "One or more fields are invalid");
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }
}
