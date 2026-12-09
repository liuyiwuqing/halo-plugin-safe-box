package site.muyin.safebox.service;

import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import site.muyin.safebox.model.SafeBoxGrantCreated;
import site.muyin.safebox.model.SafeBoxGrantExchange;
import site.muyin.safebox.model.SafeBoxGrantRequest;
import site.muyin.safebox.scheme.SafeBoxGrant;
import site.muyin.safebox.scheme.SafeBoxRule;

public interface SafeBoxGrantService {
    Mono<SafeBoxGrantCreated> create(SafeBoxGrantRequest request);

    Mono<ListResult<SafeBoxGrant>> list(String ruleName, int page, int size);

    Mono<SafeBoxGrant> revoke(String name);

    Mono<Void> delete(String name);

    Mono<SafeBoxGrantExchange> inspectShare(String name, String token);

    Mono<SafeBoxGrantExchange> exchangeShare(String name, String token);

    Mono<SafeBoxGrantExchange> exchangeCode(String path, String code);

    Mono<Boolean> validate(String name, SafeBoxRule rule, String path);
}
