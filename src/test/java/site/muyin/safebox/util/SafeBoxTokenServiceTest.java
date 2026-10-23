package site.muyin.safebox.util;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxCredentialService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;

class SafeBoxTokenServiceTest {
    private final SafeBoxCredentialService credentials = Mockito.mock(SafeBoxCredentialService.class);
    private final SafeBoxTokenService tokens = new SafeBoxTokenService(credentials);

    SafeBoxTokenServiceTest() {
        Mockito.when(credentials.signingKey(any())).thenReturn(Mono.just("server-side-independent-key"));
    }

    @Test
    void tokenRequiresItsRuleVersionAndIndependentServerKey() {
        var rule = rule("a");
        var token = tokens.issue(rule, 3600).block();
        assertThat(tokens.verify(token, rule).block()).isTrue();
        assertThat(tokens.verify(token, rule("b")).block()).isFalse();
        rule.getSpec().setAccessVersion("revoked");
        assertThat(tokens.verify(token, rule).block()).isFalse();
    }

    @Test
    void grantTicketCannotUnlockTheWholeRuleAsPasswordTicket() {
        var rule = rule("a");
        var token = tokens.issueGrant(rule, "grant-a", 3600).block();
        assertThat(tokens.verify(token, rule).block()).isFalse();
        assertThat(tokens.verifyGrant(token, rule).block()).contains("grant-a");
        assertThat(tokens.verifyGrant(token + "x", rule).block()).isEmpty();
        assertThat(tokens.verifyGrant("broken", rule).block()).isEmpty();
    }

    @Test
    void ticketSignedUsingAnExposedLegacyHashIsRejected() {
        var rule = rule("a");
        Mockito.when(credentials.signingKey(any())).thenReturn(Mono.just("exposed-password-hash"));
        var forged = tokens.issue(rule, 3600).block();
        Mockito.when(credentials.signingKey(any())).thenReturn(Mono.just("actual-server-key"));
        assertThat(tokens.verify(forged, rule).block()).isFalse();
    }

    static SafeBoxRule rule(String name) {
        var rule = new SafeBoxRule();
        var meta = new Metadata();
        meta.setName(name);
        rule.setMetadata(meta);
        rule.setSpec(new SafeBoxRule.Spec().setAccessVersion("v1"));
        return rule;
    }
}
