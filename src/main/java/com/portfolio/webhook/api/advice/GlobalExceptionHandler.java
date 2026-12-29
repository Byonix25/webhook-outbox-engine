package com.portfolio.webhook.api.advice;

import com.portfolio.webhook.application.exception.InvalidPayloadException;
import com.portfolio.webhook.application.exception.InvalidStateException;
import com.portfolio.webhook.application.exception.ResourceNotFoundException;
import com.portfolio.webhook.application.exception.UnauthorizedWebhookException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(UnauthorizedWebhookException.class)
    public ProblemDetail handleUnauthorized(UnauthorizedWebhookException ex) {
        return buildProblem(HttpStatus.UNAUTHORIZED, "Unauthorized Webhook", ex.getMessage());
    }

    @ExceptionHandler(InvalidPayloadException.class)
    public ProblemDetail handleInvalidPayload(InvalidPayloadException ex) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Invalid Webhook Payload", ex.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return buildProblem(HttpStatus.NOT_FOUND, "Resource Not Found", ex.getMessage());
    }

    @ExceptionHandler(InvalidStateException.class)
    public ProblemDetail handleInvalidState(InvalidStateException ex) {
        return buildProblem(HttpStatus.CONFLICT, "Invalid Event State", ex.getMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail handleDuplicateKey(DuplicateKeyException ex) {
        return buildProblem(HttpStatus.CONFLICT, "Duplicate Resource", "A resource with the same unique key already exists");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return buildProblem(HttpStatus.BAD_REQUEST, "Validation Failed", detail);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Invalid Parameter",
                "Invalid value for parameter '" + ex.getName() + "': " + ex.getValue());
    }

    private ProblemDetail buildProblem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty("timestamp", Instant.now().toString());
        return problem;
    }
}
