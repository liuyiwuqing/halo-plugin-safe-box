package site.muyin.safebox.util;

import org.junit.jupiter.api.Test;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.scheme.SafeBoxRule;

import static org.assertj.core.api.Assertions.assertThat;

class SafeBoxTokenServiceTest {

    private final SafeBoxTokenService tokenService = new SafeBoxTokenService();

    @Test
    void tokenShouldAuthorizeOnlyItsOwnRule() {
        var rule = rule("safebox-rule-a", "password-a");
        var otherRule = rule("safebox-rule-b", "password-b");

        var token = tokenService.issue(rule, 3600);

        assertThat(tokenService.verify(token, rule)).isTrue();
        assertThat(tokenService.verify(token, otherRule)).isFalse();
    }

    @Test
    void tokenShouldRejectBrokenValue() {
        assertThat(tokenService.verify("broken", rule("safebox-rule-a", "password-a"))).isFalse();
    }

    private static SafeBoxRule rule(String name, String rawPassword) {
        var rule = new SafeBoxRule();
        var metadata = new Metadata();
        metadata.setName(name);
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec()
            .setDisplayName(name)
            .setPasswordHash(PasswordHash.create(rawPassword)));
        return rule;
    }
}
