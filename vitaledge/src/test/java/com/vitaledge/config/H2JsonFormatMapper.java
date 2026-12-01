package com.vitaledge.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.format.FormatMapper;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;

/**
 * Test-only JSON FormatMapper (D-18) that repairs H2's jsonb read encoding.
 *
 * <p>H2 2.4.240's native {@code jsonb} returns values through
 * {@link java.sql.ResultSet#getString} in a double-encoded form for anything written via
 * SQL cast or implicit conversion (V2 seed literals, V3's jsonb casts): Jackson then
 * receives a JSON <em>string</em> token where it expects an array or object and every
 * JSON column read explodes with {@code MismatchedInputException ... from String value}
 * (the 5 x 500 responses in ProductCatalogTest/AssessmentFlowTest). The schema files are
 * immutable and a TEXT-backed {@code jsonb} domain cannot be created in the Flyway flow
 * (H2 reserves the name - probe-verified), so the repair happens where the string enters
 * Hibernate: this mapper unwraps a leading-quoted value whose raw inner text starts with
 * an opening brace or bracket (i.e. a document wrapped as a JSON string - never a
 * legitimate scalar) and delegates everything else to the standard Jackson mapper
 * unchanged.</p>
 *
 * <p>Activated only in the test profile through the Hibernate property
 * {@code hibernate.type.json_format_mapper} (see application-test.yml). Production
 * PostgreSQL reads and writes real jsonb and keeps Hibernate's default mapper.</p>
 */
public class H2JsonFormatMapper implements FormatMapper {

    private final FormatMapper delegate = new JacksonJsonFormatMapper();
    private static final ObjectMapper STRING_PARSER = new ObjectMapper();

    @Override
    public <T> T fromString(CharSequence string, JavaType<T> javaType, WrapperOptions options) {
        return delegate.fromString(unwrapIfDoubleEncoded(string), javaType, options);
    }

    @Override
    public <T> String toString(T value, JavaType<T> javaType, WrapperOptions options) {
        return delegate.toString(value, javaType, options);
    }

    @Override
    public boolean supportsSourceType(Class<?> sourceType) {
        return delegate.supportsSourceType(sourceType);
    }

    @Override
    public boolean supportsTargetType(Class<?> targetType) {
        return delegate.supportsTargetType(targetType);
    }

    @Override
    public <T> void writeToTarget(T value, JavaType<T> javaType, Object target, WrapperOptions options)
            throws IOException {
        delegate.writeToTarget(value, javaType, target, options);
    }

    @Override
    public <T> T readFromSource(JavaType<T> javaType, Object source, WrapperOptions options)
            throws IOException {
        return delegate.readFromSource(javaType, source, options);
    }

    /**
     * Returns the inner document when {@code input} is a JSON string that wraps an
     * object or array, for example a quoted array of quoted words; otherwise returns the
     * input unchanged. Proper JSON unescaping (quotes, backslashes, unicode escapes) is
     * done by Jackson, so the delegate receives exactly what H2 would have returned had
     * it not double-encoded the value.
     */
    static String unwrapIfDoubleEncoded(CharSequence input) {
        if (input == null) {
            return null;
        }
        String raw = input.toString();
        String trimmed = raw.trim();
        if (trimmed.length() > 2 && trimmed.charAt(0) == '"'
                && trimmed.charAt(trimmed.length() - 1) == '"') {
            String inner = trimmed.substring(1, trimmed.length() - 1);
            if (inner.startsWith("{") || inner.startsWith("[")) {
                try {
                    return STRING_PARSER.readValue(trimmed, String.class);
                } catch (IOException notJsonString) {
                    // fall through: leave the value untouched
                }
            }
        }
        return raw;
    }
}
