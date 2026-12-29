package com.xinxi.ecom.promotion.support;

import com.xinxi.ecom.commons.web.ApiException;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Builds a Spring Data {@link Pageable} from the platform query parameters page, size and sort
 * (conventions.md section 2). Unknown sort fields are rejected so that a caller cannot reach
 * internal entity properties.
 */
public final class PageRequests {

    private PageRequests() {
    }

    public static Pageable of(int page, int size, String sort, Set<String> allowedFields, Sort defaultSort) {
        if (page < 0) {
            throw ApiException.badRequest("VALIDATION_ERROR", "page must be at least 0");
        }
        if (size < 1 || size > 100) {
            throw ApiException.badRequest("VALIDATION_ERROR", "size must be between 1 and 100");
        }
        return PageRequest.of(page, size, parseSort(sort, allowedFields, defaultSort));
    }

    public static Sort parseSort(String sort, Set<String> allowedFields, Sort defaultSort) {
        if (sort == null || sort.isBlank()) {
            return defaultSort;
        }
        String[] parts = sort.split(",", 2);
        String field = parts[0].trim();
        if (!allowedFields.contains(field)) {
            throw ApiException.badRequest("VALIDATION_ERROR", "sort field " + field + " is not supported");
        }
        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length == 2) {
            String value = parts[1].trim().toLowerCase(Locale.ROOT);
            if ("desc".equals(value)) {
                direction = Sort.Direction.DESC;
            } else if (!"asc".equals(value)) {
                throw ApiException.badRequest("VALIDATION_ERROR", "sort direction must be asc or desc");
            }
        }
        return Sort.by(direction, field);
    }
}
