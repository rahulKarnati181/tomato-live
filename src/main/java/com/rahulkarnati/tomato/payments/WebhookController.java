package com.rahulkarnati.tomato.payments;

import com.rahulkarnati.tomato.common.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class WebhookController {
    private final SignatureVerifier verifier;
    private final PaymentService payments;
    private final JsonMapper json;

    // byte[] because the signature covers the exact bytes that were sent
    @PostMapping("/api/payments/webhook")
    public Map<String, String> receive(
            @RequestHeader(name = "X-Signature", required = false) String signature,
            @RequestBody byte[] rawBody) {
        verifier.verify(signature, rawBody);
        WebhookEvent event;
        try {
            event = json.readValue(rawBody, WebhookEvent.class);
        } catch (JacksonException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Body is not a valid event");
        }
        return Map.of("status", payments.handle(event));
    }
}
