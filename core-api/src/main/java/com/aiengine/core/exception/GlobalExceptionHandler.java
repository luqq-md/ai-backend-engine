package com.aiengine.core.exception;

import com.aiengine.core.config.RequestContext;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Request validation failed"
        );
        problem.setTitle("Invalid Request");

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(error.getField(), error.getDefaultMessage());
        }
        problem.setProperty("errors", fieldErrors);
        attachMetadata(problem);
        return problem;
    }

    @ExceptionHandler(RestClientResponseException.class)
    public ProblemDetail handleUpstreamHttpError(RestClientResponseException ex) {
        log.error("[{}] ai-worker returned HTTP {}: {}",
                RequestContext.currentRequestId(), ex.getStatusCode().value(), ex.getResponseBodyAsString());

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                ex.getStatusCode(),
                "Upstream AI worker error: " + ex.getResponseBodyAsString()
        );
        problem.setTitle("AI Worker Error");
        attachMetadata(problem);
        return problem;
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail handleWorkerUnreachable(ResourceAccessException ex) {
        log.error("[{}] Cannot reach ai-worker: {}", RequestContext.currentRequestId(), ex.getMessage());

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI worker service is unreachable or timed out"
        );
        problem.setTitle("Service Unavailable");
        attachMetadata(problem);
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("[{}] Unhandled exception", RequestContext.currentRequestId(), ex);

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected internal error occurred"
        );
        problem.setTitle("Internal Server Error");
        attachMetadata(problem);
        return problem;
    }
    @ExceptionHandler(CallNotPermittedException.class)
    public ProblemDetail handleCircuitBreakerOpen(CallNotPermittedException ex) {
        String requestId = RequestContext.currentRequestId();
        log.error("[{}] All LLM circuit breakers OPEN: {}", requestId, ex.getMessage());

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI providers are temporarily unavailable. Please retry shortly.");
        problem.setTitle("Service Unavailable");
        problem.setProperty("requestId", requestId);
        problem.setProperty("timestamp", Instant.now().toString());
        return problem;
    }


    private static void attachMetadata(ProblemDetail problem) {
        problem.setProperty("requestId", RequestContext.currentRequestId());
        problem.setProperty("timestamp", Instant.now().toString());
    }
}
