package site.muyin.safebox.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeBoxAttemptLimiterTest {
    @Test
    void repeatedAttemptsAreLimitedAndSuccessfulAuthenticationResetsTheBudget() {
        var limiter = new SafeBoxAttemptLimiter(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        for (int i = 0; i < 5; i++) limiter.attempt("client:rule");
        assertThatThrownBy(() -> limiter.attempt("client:rule"))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode().value()).isEqualTo(429));
        limiter.attempt("other-client:rule");
        limiter.success("client:rule");
        limiter.attempt("client:rule");
    }
}
