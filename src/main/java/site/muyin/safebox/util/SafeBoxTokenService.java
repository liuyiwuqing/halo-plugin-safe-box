package site.muyin.safebox.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxCredentialService;
import site.muyin.safebox.service.SafeBoxCredentialService.CredentialUnavailableException;

/** Signed, versioned tickets; grant tickets remain subject to a live authorization check. */
@Component
@RequiredArgsConstructor
public class SafeBoxTokenService {
    private final SafeBoxCredentialService credentials;

    public Mono<String> issue(SafeBoxRule rule, long ttlSeconds) {
        return issueGrant(rule, "-", ttlSeconds);
    }

    public Mono<String> issueGrant(SafeBoxRule rule, String grantName, long ttlSeconds) {
        return credentials.signingKey(rule).map(key -> {
            var payload = "v2:" + rule.getMetadata().getName() + ":" + version(rule) + ":"
                + Instant.now().plusSeconds(Math.max(1, ttlSeconds)).getEpochSecond() + ":" + grantName;
            return encode(payload.getBytes(StandardCharsets.UTF_8)) + "." + sign(payload, key);
        }).onErrorMap(CredentialUnavailableException.class, error ->
            new ResponseStatusException(HttpStatus.CONFLICT, "访问凭据已变更，请重新验证", error));
    }

    public Mono<Boolean> verify(String token, SafeBoxRule rule) {
        return verifyGrant(token, rule).map(grant -> grant.filter("-"::equals).isPresent());
    }

    public Mono<Optional<String>> verifyGrant(String token, SafeBoxRule rule) {
        if (token == null || token.length() > 4096 || rule == null || rule.getMetadata() == null) {
            return Mono.just(Optional.empty());
        }
        return credentials.signingKey(rule).map(key -> {
            try {
                var parts = token.split("\\.", -1);
                if (parts.length != 2) { return Optional.<String>empty(); }
                var payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
                var fields = payload.split(":", -1);
                if (fields.length != 5 || !"v2".equals(fields[0])
                    || !rule.getMetadata().getName().equals(fields[1]) || !version(rule).equals(fields[2])
                    || Instant.now().getEpochSecond() >= Long.parseLong(fields[3])
                    || !MessageDigest.isEqual(sign(payload, key).getBytes(StandardCharsets.US_ASCII),
                        parts[1].getBytes(StandardCharsets.US_ASCII))) {
                    return Optional.<String>empty();
                }
                return Optional.of(fields[4]);
            } catch (IllegalArgumentException ex) {
                return Optional.<String>empty();
            }
        }).onErrorResume(CredentialUnavailableException.class, error -> Mono.just(Optional.empty()));
    }

    public String cookieName(SafeBoxRule rule) { return "safebox_auth_" + suffix(rule); }
    public String grantCookieName(SafeBoxRule rule) { return "safebox_grant_" + suffix(rule); }

    public static String version(SafeBoxRule rule) {
        return rule.getSpec().getAccessVersion() == null ? "legacy" : rule.getSpec().getAccessVersion();
    }

    private static String suffix(SafeBoxRule rule) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(rule.getMetadata().getName().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    private static String sign(String payload, String key) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return encode(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) { throw new IllegalStateException("Unable to sign safebox token", ex); }
    }

    private static String encode(byte[] value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value); }
}
