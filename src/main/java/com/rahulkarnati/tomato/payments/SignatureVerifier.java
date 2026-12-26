package com.rahulkarnati.tomato.payments;

import com.rahulkarnati.tomato.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;


@Component
public class SignatureVerifier {
    private static final long MAX_AGE_SECONDS = 300;
    private final byte[] secret;

    public SignatureVerifier(@Value("${app.webhook.secret}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    // header looks like: t=<unix seconds>,v1=<hex signature>
    public void verify(String header, byte[] rawBody) {

        if (header == null) throw invalid();
        String t = null;
        String v1 = null;

        for (String part : header.split(",")) {
            String p = part.trim();
            if (p.startsWith("t=")) t = p.substring(2);
            if (p.startsWith("v1=")) v1 = p.substring(3);
        }
        if (t == null || v1 == null) throw invalid();

        // constant-time compare, so response time leaks nothing about the signature
        if (!MessageDigest.isEqual(sign(t, rawBody).getBytes(StandardCharsets.UTF_8),
                v1.getBytes(StandardCharsets.UTF_8))) throw invalid();

        try {
            long age = Math.abs(Instant.now().getEpochSecond() - Long.parseLong(t));
            if (age > MAX_AGE_SECONDS) throw invalid();
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private String sign(String t, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(rawBody));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE",
                "Webhook signature is missing, wrong or expired");
    }
}
