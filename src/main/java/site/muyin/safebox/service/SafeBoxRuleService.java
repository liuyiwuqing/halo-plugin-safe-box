package site.muyin.safebox.service;

import org.springframework.data.domain.Sort;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.query.SafeBoxRuleQuery;
import site.muyin.safebox.scheme.SafeBoxRule;

/**
 * 保险箱规则服务。
 *
 * @author Lywq
 * @since 1.0.0
 */
public interface SafeBoxRuleService {

    Mono<SafeBoxRule> create(SafeBoxRuleRequest request);

    Mono<SafeBoxRule> update(SafeBoxRuleRequest request);

    Mono<SafeBoxRule> getByName(String name);

    Mono<SafeBoxRule> deleteByName(String name);

    Mono<SafeBoxRule> revokeAccess(String name);

    Mono<ListResult<SafeBoxRule>> list(SafeBoxRuleQuery query);

    Mono<ListResult<SafeBoxRule>> list(ListOptions listOptions, PageRequest pageRequest);

    Flux<SafeBoxRule> listAll(ListOptions listOptions, Sort sort);

    Mono<SafeBoxRule> findMatchedRule(String path);

    Mono<SafeBoxRule> findMatchedRule(String path, SafeBoxRuleTargetType targetType);

    Mono<SafeBoxRuleMatchPreview> previewMatch(String path);

    Mono<SafeBoxRuleMatchPreview> previewMatch(String path, SafeBoxRuleTargetType targetType);

    Mono<Boolean> verifyPassword(SafeBoxRule rule, String rawPassword);

    Mono<String> passwordHash(SafeBoxRule rule);
}
