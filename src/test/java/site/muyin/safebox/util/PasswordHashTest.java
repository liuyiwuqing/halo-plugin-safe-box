package site.muyin.safebox.util;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PasswordHashTest {
    @Test
    void newPasswordsUseSlowSaltedHashAndVerifyOnlyCorrectValue() {
        var hash = PasswordHash.create("secret-123");
        assertThat(hash).startsWith("pbkdf2-sha256$");
        assertThat(hash).isNotEqualTo(PasswordHash.create("secret-123"));
        assertThat(PasswordHash.matches("secret-123", hash)).isTrue();
        assertThat(PasswordHash.matches("wrong", hash)).isFalse();
        assertThat(PasswordHash.matches("secret-123", "broken")).isFalse();
    }

    @Test
    void legacySha256PasswordsRemainReadable() {
        assertThat(PasswordHash.matches("secret", "sha256$0000$af2f13b25459cfed4a4c95382cf7f491848737730f333dadc20c557b7d0a84a5"))
            .isTrue();
    }
}
