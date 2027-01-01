package com.tarkev.ordersupport.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who is calling (14.05): a short-lived token in the JWT format (HS256), signed by the chat backend or the staff tool
 * with a shared key. The first key signs; every key verifies, so a key can be rotated without a moment of refusals.
 */
public final class CallerTokens {
    public record Caller(String subject, String role) {
    }

    record Claims(String sub, String role, long exp) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Base64.Encoder ENCODE = Base64.getUrlEncoder().withoutPadding();
    private static final String HEADER = ENCODE.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final List<byte[]> keys;
    private final Clock clock;

    public CallerTokens(List<String> base64Keys, Clock clock) {
        this.keys = base64Keys.stream().map(Base64.getDecoder()::decode).toList();
        this.clock = clock;
    }

    public String sign(String subject, String role, Duration lifetime) {
        var claims = new Claims(subject, role, clock.instant().plus(lifetime).getEpochSecond());
        String payload = ENCODE.encodeToString(JSON.writeValueAsBytes(claims));
        return HEADER + "." + payload + "." + ENCODE.encodeToString(hmac(keys.getFirst(), HEADER + "." + payload));
    }

    /** The caller, if the token is well formed, signed by one of the keys and not expired. */
    public Optional<Caller> verify(String token) {
        String[] parts = token.split("\\.");
        if (parts.length != 3 || !parts[0].equals(HEADER)) {
            return Optional.empty();
        }
        byte[] signature = Base64.getUrlDecoder().decode(parts[2]);
        boolean signed = keys.stream().anyMatch(key -> MessageDigest.isEqual(hmac(key, parts[0] + "." + parts[1]), signature));
        if (!signed) {
            return Optional.empty();
        }
        var claims = JSON.readValue(Base64.getUrlDecoder().decode(parts[1]), Claims.class);
        return claims.exp() > clock.instant().getEpochSecond() ? Optional.of(new Caller(claims.sub(), claims.role()))
                : Optional.empty();
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** For the project's own clients (TrafficReplay, Burst): the first key of ASSISTANT_CALLER_KEYS. */
    public static String bearer(String subject, String role) {
        var tokens = new CallerTokens(List.of(System.getenv("ASSISTANT_CALLER_KEYS").split(",")), Clock.systemUTC());
        return "Bearer " + tokens.sign(subject, role, Duration.ofMinutes(5));
    }

    /** A token for curl: {@code ./gradlew -q run -Pmain=...CallerTokens --args="I-7 inspector"}. */
    public static void main(String[] args) {
        System.out.println(bearer(args[0], args[1]));
    }
}
