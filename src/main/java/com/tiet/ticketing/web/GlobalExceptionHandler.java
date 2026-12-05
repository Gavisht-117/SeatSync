package com.tiet.ticketing.web;

import com.tiet.ticketing.dto.ApiError;
import com.tiet.ticketing.exception.TicketingException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

import java.io.IOException;
import java.util.List;

/**
 * Translates every exception into the uniform {@link ApiError} body. Business exceptions carry
 * their own status and code; infrastructure failures that mean "someone beat you to the seat"
 * (optimistic lock clash, unique-constraint violation) are reported as a 409 conflict.
 */
@RestControllerAdvice(annotations = RestController.class)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(TicketingException.class)
    public ResponseEntity<ApiError> handleBusiness(TicketingException e) {
        return ResponseEntity.status(e.getStatus())
                .body(ApiError.of(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException e) {
        List<String> details = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .toList();
        return ResponseEntity.badRequest()
                .body(ApiError.of("VALIDATION_FAILED", "Please correct the highlighted fields.", details));
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<ApiError> handleRace(Exception e) {
        // Reached only from paths that write without charging; the checkout path translates these
        // itself so it can report the refund.
        log.warn("Concurrency guard rejected a write: {}", e.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("SEAT_UNAVAILABLE",
                "Another customer got to one of these seats first. Please pick different seats."));
    }

    /**
     * A browser that navigates away mid-stream aborts its Server-Sent Events connection. That is
     * normal client behaviour, not a server fault, and nothing can be written back: the response
     * is already committed with {@code text/event-stream}, so trying to serialise an error body
     * only produces a second, noisier failure. Swallow it at debug level.
     */
    @ExceptionHandler({AsyncRequestNotUsableException.class, IOException.class})
    @ResponseStatus(HttpStatus.OK)
    public void handleClientDisconnected(Exception e) {
        log.debug("Client disconnected mid-response: {}", e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception e, HttpServletRequest request) {
        log.error("Unhandled error on {} {}", request.getMethod(), request.getRequestURI(), e);
        // Do not promise anything about the customer's money here: this handler cannot know
        // whether a charge happened. The checkout path reports refunds itself.
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiError.of(
                "INTERNAL_ERROR", "Something went wrong at our end. Please try again."));
    }
}
