package com.xinxi.ecom.product.support;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Converts the JSON object of SKU specs between the database column and the API representation.
 */
@Component
public class SpecsJson {

    private static final TypeReference<Map<String, String>> TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public SpecsJson(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, String> read(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> specs = objectMapper.readValue(json, TYPE);
            return specs == null ? new LinkedHashMap<>() : specs;
        } catch (RuntimeException e) {
            return new LinkedHashMap<>();
        }
    }

    public String write(Map<String, String> specs) {
        if (specs == null) {
            return "{}";
        }
        return objectMapper.writeValueAsString(specs);
    }
}
