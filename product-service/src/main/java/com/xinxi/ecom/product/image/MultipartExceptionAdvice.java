package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ProblemResponse;
import com.xinxi.ecom.commons.web.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Maps a request that exceeds the multipart limits to the documented code IMAGE_TOO_LARGE instead
 * of the generic internal error.
 */
@RestControllerAdvice
public class MultipartExceptionAdvice {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemResponse> handleTooLarge(MaxUploadSizeExceededException ex,
            HttpServletRequest request) {
        return ProblemResponses.response(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Image too large",
                "The upload exceeds the maximum request size", request, List.of());
    }
}
