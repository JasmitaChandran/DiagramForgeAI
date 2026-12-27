package dev.diagramforge.platform;

import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.core.annotation.Order;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
@Order(-10)
public class ApiErrors {
    @ExceptionHandler(Exception.class)
    ProblemDetail error(Exception error, jakarta.servlet.http.HttpServletResponse response) {
        HttpStatus status = switch (error) {
            case ResponseStatusException e -> HttpStatus.valueOf(e.getStatusCode().value());
            case ErrorResponse e -> HttpStatus.valueOf(e.getStatusCode().value());
            case HttpMessageNotReadableException e -> HttpStatus.BAD_REQUEST;
            case MethodArgumentTypeMismatchException e -> HttpStatus.BAD_REQUEST;
            case ConstraintViolationException e -> HttpStatus.BAD_REQUEST;
            case DataAccessException e -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        // Validation exceptions can include rejected credentials. Never echo exception messages.
        if (status == HttpStatus.TOO_MANY_REQUESTS) response.setHeader("Retry-After", "5");
        var problem = ProblemDetail.forStatus(status);
        problem.setProperty("correlationId", RequestContext.id());
        return problem;
    }
}
