package com.sabbpe.nttdata.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;

import java.util.Set;

@Slf4j
public class LogJsonUtil {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private static final String MASK = "***";
    private static final Set<String> SENSITIVE_KEY_PARTS = Set.of(
            "password",
            "token",
            "secret",
            "signature",
            "hash",
            "encdata",
            "aeskey",
            "iv",
            "authorization"
    );

    private LogJsonUtil() {
    }

    public static String toJson(Object value) {
        if (value == null) {
            return "null";
        }
        try {
            var jsonNode = OBJECT_MAPPER.valueToTree(value);
            maskSensitive(jsonNode);
            return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(jsonNode);
        } catch (Exception e) {
            log.warn("Failed to serialize object for logging: {}", e.getMessage());
            return String.valueOf(value);
        }
    }

    private static void maskSensitive(com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            var objectNode = (com.fasterxml.jackson.databind.node.ObjectNode) node;
            var fields = objectNode.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String key = entry.getKey();
                var child = entry.getValue();
                if (isSensitiveKey(key) && !child.isNull()) {
                    objectNode.put(key, MASK);
                } else {
                    maskSensitive(child);
                }
            }
            return;
        }
        if (node.isArray()) {
            for (var child : node) {
                maskSensitive(child);
            }
        }
    }

    private static boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase();
        if ("key".equals(normalized) || "iv".equals(normalized)) {
            return true;
        }
        for (String part : SENSITIVE_KEY_PARTS) {
            if (normalized.contains(part)) {
                return true;
            }
        }
        return false;
    }
}
