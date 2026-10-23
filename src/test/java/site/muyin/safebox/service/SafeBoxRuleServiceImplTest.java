package site.muyin.safebox.service;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Unstructured;
import run.halo.app.extension.Secret;
import run.halo.app.plugin.ReactiveSettingFetcher;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.impl.SafeBoxRuleServiceImpl;
import site.muyin.safebox.util.PasswordHash;
import site.muyin.safebox.util.PathPatternMatcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

class SafeBoxRuleServiceImplTest {

    private final SafeBoxRuleServiceImpl service = new SafeBoxRuleServiceImpl(null, new PathPatternMatcher(), null, null);

    @Test
    void createShouldUseConfiguredDefaultTtlWhenNotSpecified() {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.create(any(Unstructured.class)))
            .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        var settingFetcher = settings(7200L);
        var ruleService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settingFetcher, credentials(client));

        var created = ruleService.create(new SafeBoxRuleRequest()
            .setDisplayName("默认有效期")
            .setPathPatterns(List.of("/upload/**"))
            .setPassword("secret")).block();

        assertThat(created).isNotNull();
        assertThat(created.getSpec().getTtlSeconds()).isEqualTo(7200L);
        assertThat(created.getSpec().getPasswordHash()).isNull();
        assertThat(created.getSpec().getCredentialSecretName()).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 59, 604801, Long.MAX_VALUE})
    void createShouldRejectOutOfRangeTtl(long ttl) {
        assertThatThrownBy(() -> service.buildCreateRule(new SafeBoxRuleRequest()
            .setDisplayName("非法有效期")
            .setPathPatterns(List.of("/upload/**"))
            .setTtlSeconds(ttl)
            .setPassword("secret")))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @ParameterizedTest
    @ValueSource(longs = {60, 604800})
    void createShouldAcceptTtlBoundaries(long ttl) {
        var created = service.buildCreateRule(new SafeBoxRuleRequest()
            .setDisplayName("有效期边界")
            .setPathPatterns(List.of("/upload/**"))
            .setTtlSeconds(ttl)
            .setPassword("secret"));

        assertThat(created.getSpec().getTtlSeconds()).isEqualTo(ttl);
    }

    @Test
    void buildCreateRuleShouldLeaveCredentialsOutOfSpecAndFillDefaults() {
        var rule = service.buildCreateRule(new SafeBoxRuleRequest()
            .setDisplayName("Attachment Vault")
            .setPathPatterns(List.of("/upload/**"))
            .setPassword("secret"));

        assertThat(rule.getMetadata().getName()).isEqualTo("safebox-rule-attachment-vault");
        assertThat(rule.getSpec().getTargetType()).isEqualTo(SafeBoxRuleTargetType.ATTACHMENT);
        assertThat(rule.getSpec().getEnabled()).isTrue();
        assertThat(rule.getSpec().getPriority()).isZero();
        assertThat(rule.getSpec().getTtlSeconds()).isEqualTo(3600);
        assertThat(rule.getSpec().getExcludePathPatterns()).isEmpty();
        assertThat(rule.getSpec().getPasswordHash()).isNull();
    }

    @Test
    void buildUpdateRuleShouldKeepPasswordWhenRequestPasswordIsBlank() {
        var rule = service.buildCreateRule(new SafeBoxRuleRequest()
            .setDisplayName("Attachment Vault")
            .setPathPatterns(List.of("/upload/**"))
            .setPassword("secret"));
        var oldHash = PasswordHash.create("legacy-secret");
        rule.getSpec().setPasswordHash(oldHash);

        var updated = service.buildUpdateRule(new SafeBoxRuleRequest()
            .setName(rule.getMetadata().getName())
            .setDisplayName("Attachment Vault")
            .setDescription("protected")
            .setPassword(""), rule);

        assertThat(updated.getSpec().getDescription()).isEqualTo("protected");
        assertThat(updated.getSpec().getPasswordHash()).isEqualTo(oldHash);
    }

    @Test
    void createShouldRejectAttachmentPathCoveredByEnabledRule() {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenReturn(Flux.just(rule("report", 20, "/upload/private/report.pdf")));
        Mockito.when(client.create(any()))
            .thenReturn(Mono.error(new AssertionError("不应该创建重复附件规则")));
        var createService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var thrown = org.assertj.core.api.Assertions.catchThrowable(() -> createService.create(new SafeBoxRuleRequest()
                .setDisplayName("年度报告规则")
                .setPathPatterns(List.of("/upload/private/report.pdf"))
                .setPassword("secret")).block());

        assertThat(thrown).isInstanceOf(ResponseStatusException.class);
        var exception = (ResponseStatusException) thrown;
        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason())
            .contains("已有启用规则")
            .contains("report");

        Mockito.verify(client, Mockito.never()).create(any());
    }

    @Test
    void createShouldAllowAttachmentPathCoveredOnlyByParentRule() {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenReturn(Flux.just(rule("private-root", 20, "/upload/private/**")));
        Mockito.when(client.create(any(Unstructured.class)))
            .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        var createService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var created = createService.create(new SafeBoxRuleRequest()
            .setDisplayName("年度报告规则")
            .setPathPatterns(List.of("/upload/private/report.pdf"))
            .setPassword("secret")).block();

        assertThat(created).isNotNull();
        assertThat(created.getSpec().getPathPatterns()).containsExactly("/upload/private/report.pdf");
        Mockito.verify(client).create(any(Unstructured.class));
    }

    @Test
    void updateShouldKeepExistingTtlWhenOmitted() {
        var existing = rule("report", 10, "/upload/report.pdf");
        existing.getSpec().setTtlSeconds(600L);
        var client = updateClient(existing, List.of(existing));
        var ruleService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(7200L), credentials(client));

        var updated = ruleService.update(new SafeBoxRuleRequest().setName("report").setDescription("更新说明"))
            .block();

        assertThat(updated).isNotNull();
        assertThat(updated.getSpec().getTtlSeconds()).isEqualTo(600L);
    }

    @Test
    void updateShouldRejectClearingNonSitePathsWithoutChangingFetchedRule() {
        var existing = rule("report", 10, "/upload/report.pdf");

        assertThatThrownBy(() -> service.buildUpdateRule(new SafeBoxRuleRequest().setName("report")
            .setPathPatterns(List.of(" ")), existing))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(existing.getSpec().getPathPatterns()).containsExactly("/upload/report.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/upload/report.pdf", "/upload/../private", "/upload/a#fragment",
        "/upload/\\private", "/private/report.pdf"})
    void createShouldRejectInvalidOrUnreachableAttachmentPatterns(String pattern) {
        assertThatThrownBy(() -> service.buildCreateRule(new SafeBoxRuleRequest().setDisplayName("附件")
            .setPathPatterns(List.of(pattern)).setPassword("secret")))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void updateShouldRejectChangingToAnExistingExactPath() {
        var existing = rule("report", 10, "/upload/old.pdf");
        var client = updateClient(existing, List.of(existing, rule("other", 0, "/upload/new.pdf")));
        var ruleService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        assertThatThrownBy(() -> ruleService.update(new SafeBoxRuleRequest().setName("report")
            .setPathPatterns(List.of("/upload/new.pdf"))).block())
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        Mockito.verify(client, Mockito.never()).update(any());
    }

    @Test
    void reenableShouldRejectExistingExactPathButAllowDisabledDraft() {
        var existing = rule("report", 10, "/upload/report.pdf");
        existing.getSpec().setEnabled(false);
        var client = updateClient(existing, List.of(rule("other", 0, "/upload/report.pdf")));
        var ruleService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var draft = ruleService.update(new SafeBoxRuleRequest().setName("report").setDescription("草稿"))
            .block();
        assertThat(draft).isNotNull();
        assertThat(draft.getSpec().getEnabled()).isFalse();
        assertThatThrownBy(() -> ruleService.update(new SafeBoxRuleRequest().setName("report").setEnabled(true))
            .block())
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void updateShouldAllowParentChildRulesAndIgnoreItselfInConflictCheck() {
        var existing = rule("report", 10, "/upload/private/report.pdf");
        var client = updateClient(existing, List.of(existing, rule("parent", 0, "/upload/private/**")));
        var ruleService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var updated = ruleService.update(new SafeBoxRuleRequest().setName("report").setPriority(50)).block();

        assertThat(updated).isNotNull();
        assertThat(updated.getSpec().getPriority()).isEqualTo(50);
    }

    @Test
    void selectBestMatchedRuleShouldPreferMoreSpecificAttachmentRouteWhenPriorityIsSame() {
        var parentRule = rule("parent", 0, "/upload/private");
        var childRule = rule("child", 0, "/upload/private/reports");

        var matchedRule = service.selectBestMatchedRule(
            List.of(parentRule, childRule),
            "/upload/private/reports/2026.pdf"
        );

        assertThat(matchedRule).containsSame(childRule);
    }

    @Test
    void legacyRuleWithoutTargetTypeShouldOnlyProtectAttachmentPaths() {
        var legacyRule = rule("legacy", 0, "/private-page");

        assertThat(service.selectBestMatchedRule(List.of(legacyRule), "/private-page")).isEmpty();
        assertThat(service.selectBestMatchedRule(List.of(legacyRule), "/upload/private/file.pdf")).isEmpty();
    }

    @Test
    void routeTargetRuleShouldProtectNonUploadThemeRoute() {
        var routeRule = rule("private-page", 0, "/private-page", SafeBoxRuleTargetType.ROUTE);

        assertThat(service.selectBestMatchedRule(List.of(routeRule), "/private-page"))
            .containsSame(routeRule);
    }

    @Test
    void siteTargetRuleShouldProtectThemeRoutesAndRespectExclusions() {
        var siteRule = rule("site", 0, "/**", SafeBoxRuleTargetType.SITE);
        siteRule.getSpec().setExcludePathPatterns(List.of("/public/**"));

        assertThat(service.selectBestMatchedRule(List.of(siteRule), "/")).containsSame(siteRule);
        assertThat(service.selectBestMatchedRule(List.of(siteRule), "/archives")).containsSame(siteRule);
        assertThat(service.selectBestMatchedRule(List.of(siteRule), "/public/about")).isEmpty();
        assertThat(service.selectBestMatchedRule(List.of(siteRule),
            "/apis/console.safebox.muyin.site/v1alpha1/rules/list")).isEmpty();
    }

    @Test
    void selectBestMatchedRuleShouldKeepPriorityBeforeSpecificity() {
        var parentRule = rule("parent", 10, "/upload/private");
        var childRule = rule("child", 0, "/upload/private/reports");

        var matchedRule = service.selectBestMatchedRule(
            List.of(parentRule, childRule),
            "/upload/private/reports/2026.pdf"
        );

        assertThat(matchedRule).containsSame(parentRule);
    }

    @Test
    void selectMatchedRulesShouldExposeFinalHitPriorityAcrossInheritedParentRules() {
        var inheritedHighPriorityRule = rule("inherited-high", 50, "/upload/private");
        var directRule = rule("direct", 10, "/upload/private/reports");
        var inheritedLowPriorityRule = rule("inherited-low", 0, "/upload");
        var disabledRule = rule("disabled", 100, "/upload/private/reports");
        disabledRule.getSpec().setEnabled(false);

        var matchedRules = service.selectMatchedRules(
            List.of(inheritedLowPriorityRule, disabledRule, directRule, inheritedHighPriorityRule),
            "/upload/private/reports/2026.pdf"
        );

        assertThat(matchedRules)
            .extracting(matchedRule -> matchedRule.rule().getMetadata().getName())
            .containsExactly("inherited-high", "direct", "inherited-low");
        assertThat(matchedRules.get(0).pathMatch().pattern()).isEqualTo("/upload/private");
    }

    @Test
    void previewMatchedRulesShouldNormalizeAttachmentUrlAndExposeSortedDebugRows() {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenReturn(Flux.fromIterable(List.of(
                rule("parent", 10, "/upload/private"),
                rule("specific", 10, "/upload/private/reports"),
                rule("highest-priority", 50, "/upload/private/**")
            )));
        var previewService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var preview = previewService.previewMatch(
            "https://example.com/upload/private/reports/2026.pdf?download=1"
        ).block();

        assertThat(preview).isNotNull();
        assertThat(preview.getNormalizedPath()).isEqualTo("/upload/private/reports/2026.pdf");
        assertThat(preview.getMatches())
            .extracting(match -> match.getRuleName(), match -> match.getSourcePath(),
                match -> match.getPriority(), match -> match.getSpecificity(), match -> match.getRank(),
                match -> match.getFinalHit())
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("highest-priority", "/upload/private", 50, 2013, 1, true),
                org.assertj.core.groups.Tuple.tuple("specific", "/upload/private/reports", 10, 3020, 2, false),
                org.assertj.core.groups.Tuple.tuple("parent", "/upload/private", 10, 2013, 3, false)
            );
    }

    @Test
    void previewMatchedRulesShouldUseRootSourcePathForCatchAllRule() {
        var preview = service.buildMatchPreview(
            List.of(rule("root", 0, "/**")),
            "/upload/public/file.pdf"
        );

        assertThat(preview.getMatches()).singleElement()
            .satisfies(match -> {
                assertThat(match.getMatchedPattern()).isEqualTo("/**");
                assertThat(match.getSourcePath()).isEqualTo("/");
            });
    }

    @Test
    void previewMatchedRulesShouldExposeTargetTypeAndSupportTargetTypeFilter() {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenReturn(Flux.fromIterable(List.of(
                rule("attachment", 0, "/upload/**", SafeBoxRuleTargetType.ATTACHMENT),
                rule("route", 0, "/private-page", SafeBoxRuleTargetType.ROUTE)
            )));
        var previewService = new SafeBoxRuleServiceImpl(client, new PathPatternMatcher(), settings(3600L), credentials(client));

        var preview = previewService.previewMatch("/private-page", SafeBoxRuleTargetType.ROUTE).block();

        assertThat(preview).isNotNull();
        assertThat(preview.getMatches()).singleElement()
            .satisfies(match -> {
                assertThat(match.getRuleName()).isEqualTo("route");
                assertThat(match.getTargetType()).isEqualTo(SafeBoxRuleTargetType.ROUTE);
            });
    }

    private static ReactiveExtensionClient updateClient(SafeBoxRule existing, List<SafeBoxRule> enabledRules) {
        var client = Mockito.mock(ReactiveExtensionClient.class);
        Mockito.when(client.fetch(SafeBoxRule.class, existing.getMetadata().getName())).thenReturn(Mono.just(existing));
        Mockito.when(client.listAll(eq(SafeBoxRule.class), any(), any(Sort.class)))
            .thenReturn(Flux.fromIterable(enabledRules));
        Mockito.when(client.update(any(Unstructured.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        return client;
    }

    private static SafeBoxCredentialService credentials(ReactiveExtensionClient client) {
        Mockito.when(client.create(any(Secret.class)))
            .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        return new SafeBoxCredentialService(client);
    }

    private static ReactiveSettingFetcher settings(long ttlSeconds) {
        var fetcher = Mockito.mock(ReactiveSettingFetcher.class);
        Mockito.when(fetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class))
            .thenReturn(Mono.just(new SafeBoxSetting().setEnabled(true).setDefaultTtlSeconds(ttlSeconds)));
        return fetcher;
    }

    private static SafeBoxRule rule(String name, int priority, String pathPattern) {
        return rule(name, priority, pathPattern, null);
    }

    private static SafeBoxRule rule(String name, int priority, String pathPattern,
        SafeBoxRuleTargetType targetType) {
        var metadata = new Metadata();
        metadata.setName(name);
        var rule = new SafeBoxRule();
        rule.setMetadata(metadata);
        rule.setSpec(new SafeBoxRule.Spec()
            .setDisplayName(name)
            .setEnabled(true)
            .setTargetType(targetType)
            .setPriority(priority)
            .setPathPatterns(List.of(pathPattern))
            .setPasswordHash(PasswordHash.create("secret")));
        return rule;
    }
}
