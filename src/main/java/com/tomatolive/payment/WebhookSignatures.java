package com.tomatolive.payment;

import com.tomatolive.common.ApiException;
import org.springframework.http.HttpStatus;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WebhookSignatures {

    private static final Pattern SIGNATURE = Pattern.compile("t=([0-9]{1,12}),v1=([a-fA-F0-9]{64})");

    private WebhookSignatures() {
    }

    public static void verify(String secret, String header, byte[] body, Instant now, long toleranceSeconds) {
        if (header == null || secret == null || secret.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
        }
        Matcher matcher = SIGNATURE.matcher(header.trim());
        if (!matcher.matches()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
        }
        long timestamp = Long.parseLong(matcher.group(1));
        if (Math.abs(now.getEpochSecond() - timestamp) > toleranceSeconds) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
        }
        byte[] expected;
        try {
            expected = HexFormat.of().parseHex(matcher.group(2));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
        }
        byte[] actual = sign(secret, timestamp, body);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature or timestamp");
        }
    }

    public static String header(String secret, long timestampSeconds, byte[] body) {
        String digest = HexFormat.of().formatHex(sign(secret, timestampSeconds, body));
        return "t=" + timestampSeconds + ",v1=" + digest;
    }

    private static byte[] sign(String secret, long timestampSeconds, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestampSeconds + ".").getBytes(StandardCharsets.US_ASCII));
            mac.update(body);
            return mac.doFinal();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
