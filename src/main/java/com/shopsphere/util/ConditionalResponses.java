package com.shopsphere.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.dto.common.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import org.springframework.web.context.request.WebRequest;

import java.time.Duration;

/**
 * HTTP conditional GETs for public catalogue reads. The ETag is derived from the response
 * <em>data</em> only. Hashing the whole body would not work because the envelope's
 * {@code timestamp} changes on every response. A client that sends a matching
 * {@code If-None-Match} gets {@code 304 Not Modified} with no body.
 */
@Component
public class ConditionalResponses {

    private static final CacheControl PUBLIC_REVALIDATE = CacheControl.maxAge(Duration.ZERO).cachePublic().mustRevalidate();

    private final ObjectMapper objectMapper;

    public ConditionalResponses(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public <T> ResponseEntity<ApiResponse<T>> okWithEtag(WebRequest request, String message, T data) {
        String etag = etagOf(data);
        if (request.checkNotModified(etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(PUBLIC_REVALIDATE).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(PUBLIC_REVALIDATE).body(ApiResponse.ok(message, data));
    }

    String etagOf(Object data) {
        try {
            return "\"" + DigestUtils.md5DigestAsHex(objectMapper.writeValueAsBytes(data)) + "\"";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not compute ETag", e);
        }
    }
}
