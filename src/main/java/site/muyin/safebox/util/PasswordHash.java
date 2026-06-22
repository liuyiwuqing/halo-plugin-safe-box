package site.muyin.safebox.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.util.StringUtils;

/**
 * 密码哈希工具。
 *
 * @author Lywq
 * @since 1.0.0
 */
public final class PasswordHash {

    private static final String PREFIX = "sha256";

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHash() {
    }

    public static String create(String rawPassword) {
        if (!StringUtils.hasText(rawPassword)) {
            throw new IllegalArgumentException("password must not be blank");
        }
        var salt = new byte[16];
        RANDOM.nextBytes(salt);
        var saltHex = HexFormat.of().formatHex(salt);
        return PREFIX + "$" + saltHex + "$" + digest(saltHex, rawPassword);
    }

    public static boolean matches(String rawPassword, String storedHash) {
        if (!StringUtils.hasText(rawPassword) || !StringUtils.hasText(storedHash)) {
            return false;
        }
        var parts = storedHash.split("\\$");
        if (parts.length != 3 || !PREFIX.equals(parts[0])) {
            return false;
        }
        var expected = digest(parts[1], rawPassword);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            parts[2].getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String digest(String saltHex, String rawPassword) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(saltHex.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(rawPassword.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
