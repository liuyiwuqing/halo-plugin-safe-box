package site.muyin.safebox.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordHashTest {

    @Test
    void createShouldNotStoreRawPassword() {
        var hash = PasswordHash.create("secret-123");

        assertThat(hash).startsWith("sha256$");
        assertThat(hash).doesNotContain("secret-123");
    }

    @Test
    void matchesShouldVerifyCorrectPasswordOnly() {
        var hash = PasswordHash.create("secret-123");

        assertThat(PasswordHash.matches("secret-123", hash)).isTrue();
        assertThat(PasswordHash.matches("wrong", hash)).isFalse();
        assertThat(PasswordHash.matches("secret-123", "broken")).isFalse();
    }
}
