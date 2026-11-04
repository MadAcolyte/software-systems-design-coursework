package phishing_simulation.com.phishing_simulation_system.backend.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import phishing_simulation.com.phishing_simulation_system.api.ApiError;
import phishing_simulation.com.phishing_simulation_system.service.exception.AccessDeniedException;
import phishing_simulation.com.phishing_simulation_system.service.exception.FieldValidationException;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

@RestControllerAdvice
public class ApiErrors {
    static ApiError body(ApiFailure failure, HttpServletRequest request) {
        return new ApiError(failure.code, failure.getMessage(), failure.fields, (String) request.getAttribute("correlationId"));
    }

    static ApiFailure classify(Exception error) {
        ApiFailure failure;

        if (error instanceof ApiFailure api) failure = api;
        else if (error instanceof FieldValidationException fields)
            failure = new ApiFailure(400, "INVALID_FIELDS", "Check the supplied fields", fields.fields());
        else if (error instanceof AccessDeniedException)
            failure = new ApiFailure(403, "FORBIDDEN", "Permission denied");
        else if (error instanceof ResourceNotFoundException || error instanceof NoResourceFoundException)
            failure = new ApiFailure(404, "NOT_FOUND", "Resource not found");
        else if (error instanceof HttpMessageNotReadableException || error instanceof IllegalArgumentException
                || error instanceof org.springframework.web.bind.ServletRequestBindingException
                || error instanceof org.springframework.beans.TypeMismatchException)
            failure = new ApiFailure(400, "INVALID_REQUEST", "Invalid request");
        else if (error instanceof OptimisticLockException || error instanceof IllegalStateException)
            failure = new ApiFailure(409, "CONFLICT", "Operation conflicts with the current state");
        else if (error instanceof HttpRequestMethodNotSupportedException)
            failure = new ApiFailure(405, "METHOD_NOT_ALLOWED", "Method not allowed");
        else if (error instanceof org.springframework.web.HttpMediaTypeNotSupportedException)
            failure = new ApiFailure(415, "UNSUPPORTED_MEDIA_TYPE", "Send application/json");
        else failure = new ApiFailure(500, "INTERNAL_ERROR", "Request could not be completed");
        return failure;
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handle(Exception error, HttpServletRequest request) {
        ApiFailure failure = classify(error);
        return ResponseEntity.status(failure.status).body(body(failure, request));
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    abstract static class ErrorJson {
    }
}
