package site.muyin.safebox.service;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Bounded per-instance failure budget; use a trusted edge limit as well for multiple replicas. */
@Component
public class SafeBoxAttemptLimiter {
    private final Clock clock;
    private final LinkedHashMap<String, Budget> budgets = new LinkedHashMap<>();
    public SafeBoxAttemptLimiter() { this(Clock.systemUTC()); }
    SafeBoxAttemptLimiter(Clock clock) { this.clock = clock; }
    private record Budget(int attempts, long until) { }

    public synchronized void attempt(String key) {
        long now = clock.millis();
        var budget = budgets.get(key);
        if (budget != null && budget.until > now && budget.attempts >= 5) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "尝试次数过多，请在 5 分钟后重试");
        }
        if (budget == null || budget.until <= now) { budget = new Budget(0, now + 300_000); }
        if (budgets.size() >= 10_000 && !budgets.containsKey(key)) {
            budgets.remove(budgets.keySet().iterator().next());
        }
        budgets.put(key, new Budget(budget.attempts + 1, budget.until));
    }

    public synchronized void success(String key) { budgets.remove(key); }

    /** 不信任转发头，只使用连接对端地址；解锁接口与 URL 密码模式共用同一预算。 */
    public static String clientKey(Optional<InetSocketAddress> remoteAddress) {
        return remoteAddress.map(SafeBoxAttemptLimiter::clientKey).orElse("unknown");
    }

    public static String clientKey(InetSocketAddress address) {
        return address == null ? "unknown"
            : (address.getAddress() == null ? address.getHostString() : address.getAddress().getHostAddress());
    }
}
