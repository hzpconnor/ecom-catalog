package com.xinxi.ecom.promotion.support;

import com.xinxi.ecom.commons.web.ProblemResponse;
import com.xinxi.ecom.commons.web.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Turns the framework exceptions of a malformed request into problem details. Without this advice
 * they would fall into the generic handler of ecom-commons and answer 500.
 */
@RestControllerAdvice
public class ClientErrorAdvice {

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
            HttpServletRequest request) {
        return ProblemResponses.response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Validation failed",
                "Parameter " + ex.getName() + " has an invalid value", request, List.of());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemResponse> handleMissingParameter(MissingServletRequestParameterException ex,
            HttpServletRequest request) {
        return ProblemResponses.response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Validation failed",
                "Parameter " + ex.getParameterName() + " is required", request, List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request) {
        return ProblemResponses.response(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Method not allowed",
                "Method " + ex.getMethod() + " is not supported for this path", request, List.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
            HttpServletRequest request) {
        return ProblemResponses.response(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "Unsupported media type", "Content type " + ex.getContentType() + " is not supported", request,
                List.of());
    }
}
