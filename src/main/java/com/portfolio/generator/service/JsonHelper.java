package com.portfolio.generator.service;

import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Component
public class JsonHelper {

    private final ObjectMapper objectMapper;

    public JsonHelper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize JSON", e);
        }
    }

    public <T> T fromJson(String json, TypeReference<T> typeRef, T fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, typeRef);
        } catch (Exception e) {
            return fallback;
        }
    }

    public Set<String> readStringSet(String json) {
        List<String> list = fromJson(json, new TypeReference<>() {}, List.of());
        return new LinkedHashSet<>(list);
    }

    public List<String> readStringList(String json) {
        return fromJson(json, new TypeReference<>() {}, List.of());
    }

    public Map<String, Object> readMap(String json) {
        return fromJson(json, new TypeReference<>() {}, Map.of());
    }

    public Map<String, Long> readLongMap(String json) {
        return fromJson(json, new TypeReference<>() {}, Map.of());
    }
}
