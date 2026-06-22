package site.muyin.safebox.util;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.scheme.SafeBoxRule;

/**
 * 保险箱访问令牌。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Component
public class SafeBoxTokenService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    public String issue(SafeBoxRule rule, long ttlSeconds) {
        var ruleName = rule.getMetadata().getName();
        var expiresAt = Instant.now().plusSeconds(Math.max(60, ttlSeconds)).getEpochSecond();
        var payload = ruleName + ":" + expiresAt;
        return encode(payload.getBytes(StandardCharsets.UTF_8)) + "." + sign(payload, secret(rule));
    }

    public boolean verify(String token, SafeBoxRule rule) {
        try {
            if (!StringUtils.hasText(token) || rule == null || rule.getMetadata() == null) {
                return false;
            }
            var parts = token.split("\\.");
            if (parts.length != 2) {
                return false;
            }
            var payload = decodeToString(parts[0]);
            var payloadParts = payload.split(":");
            if (payloadParts.length != 2 || !rule.getMetadata().getName().equals(payloadParts[0])) {
                return false;
            }
            if (Instant.now().getEpochSecond() > Long.parseLong(payloadParts[1])) {
                return false;
            }
            var expectedSignature = sign(payload, secret(rule));
            return java.security.MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8)
            );
        } catch (RuntimeException e) {
            return false;
        }
    }

    public String cookieName(SafeBoxRule rule) {
        var ruleName = rule.getMetadata().getName();
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            var hex = HexFormat.of().formatHex(digest.digest(ruleName.getBytes(StandardCharsets.UTF_8)));
            return "safebox_auth_" + hex.substring(0, 16);
        } catch (Exception e) {
            return "safebox_auth";
        }
    }

    private static String secret(SafeBoxRule rule) {
        if (rule.getSpec() == null || !StringUtils.hasText(rule.getSpec().getPasswordHash())) {
            return SafeBoxConstants.EXTENSION_GROUP;
        }
        return rule.getSpec().getPasswordHash();
    }

    private static String sign(String payload, String secret) {
        try {
            var mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return encode(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Unable to sign safebox token", e);
        }
    }

    private static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private static String decodeToString(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
