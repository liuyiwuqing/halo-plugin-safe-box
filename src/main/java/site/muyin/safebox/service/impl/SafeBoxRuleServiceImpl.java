package site.muyin.safebox.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.MetadataUtil;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Unstructured;
import run.halo.app.plugin.ReactiveSettingFetcher;
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.model.SafeBoxSetting;
import site.muyin.safebox.query.SafeBoxRuleQuery;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxCredentialService;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.PathPatternMatcher;
import site.muyin.safebox.util.SafeBoxProtectedPaths;

import static run.halo.app.extension.index.query.Queries.equal;

/**
 * 保险箱规则服务实现。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Service
@RequiredArgsConstructor
public class SafeBoxRuleServiceImpl implements SafeBoxRuleService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ReactiveExtensionClient client;
    private final PathPatternMatcher pathPatternMatcher;
    private final ReactiveSettingFetcher settingFetcher;
    private final SafeBoxCredentialService credentials;
    private final ObjectMapper objectMapper = Unstructured.OBJECT_MAPPER;

    @Override
    public Mono<SafeBoxRule> create(SafeBoxRuleRequest request) {
        return Mono.defer(() -> resolveDefaultTtlSeconds(request, null)
                .map(defaultTtl -> buildCreateRule(request, defaultTtl)))
            .flatMap(rule -> rejectDuplicatedExactPath(rule).thenReturn(rule))
            .flatMap(rule -> credentials.persist(rule, request.getPassword(), this::createWithReactive));
    }

    @Override
    public Mono<SafeBoxRule> update(SafeBoxRuleRequest request) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则不能为空"));
        }
        if (!StringUtils.hasText(request.getName())) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则资源名不能为空"));
        }
        return getByName(request.getName())
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "规则不存在")))
            .flatMap(oldRule -> resolveDefaultTtlSeconds(request, oldRule)
                .map(defaultTtl -> buildUpdateRule(request, oldRule, defaultTtl)))
            .flatMap(rule -> rejectDuplicatedExactPath(rule).thenReturn(rule))
            .flatMap(rule -> credentials.persist(rule, request.getPassword(), this::updateWithReactive));
    }

    @Override
    public Mono<SafeBoxRule> getByName(String name) {
        return client.fetch(SafeBoxRule.class, name);
    }

    @Override
    public Mono<SafeBoxRule> deleteByName(String name) {
        return getByName(name).flatMap(this::deleteWithReactive);
    }

    @Override
    public Mono<SafeBoxRule> revokeAccess(String name) {
        return getByName(name)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "规则不存在")))
            .flatMap(rule -> {
                var updated = objectMapper.convertValue(rule, SafeBoxRule.class);
                updated.getSpec().setPasswordHash(rule.getSpec().getPasswordHash());
                updated.getSpec().setAccessVersion(java.util.UUID.randomUUID().toString());
                return credentials.persist(updated, null, this::updateWithReactive);
            });
    }

    @Override
    public Mono<ListResult<SafeBoxRule>> list(SafeBoxRuleQuery query) {
        return list(query.toListOptions(), query.toPageRequest());
    }

    @Override
    public Mono<ListResult<SafeBoxRule>> list(ListOptions listOptions, PageRequest pageRequest) {
        return client.listBy(SafeBoxRule.class, listOptions, pageRequest);
    }

    @Override
    public Flux<SafeBoxRule> listAll(ListOptions listOptions, Sort sort) {
        return client.listAll(SafeBoxRule.class, listOptions, sort);
    }

    @Override
    public Mono<SafeBoxRule> findMatchedRule(String path) {
        return findMatchedRule(path, null);
    }

    @Override
    public Mono<SafeBoxRule> findMatchedRule(String path, SafeBoxRuleTargetType targetType) {
        return listEnabledRules()
            .flatMap(rules -> Mono.justOrEmpty(selectBestMatchedRule(rules, path, targetType)));
    }

    @Override
    public Mono<SafeBoxRuleMatchPreview> previewMatch(String path) {
        return previewMatch(path, null);
    }

    @Override
    public Mono<SafeBoxRuleMatchPreview> previewMatch(String path, SafeBoxRuleTargetType targetType) {
        return listEnabledRules()
            .map(rules -> buildMatchPreview(rules, path, targetType));
    }

    @Override
    public Mono<Boolean> verifyPassword(SafeBoxRule rule, String rawPassword) {
        if (rule == null || rule.getSpec() == null) {
            return Mono.just(false);
        }
        return credentials.verify(rule, rawPassword);
    }

    @Override
    public Mono<String> passwordHash(SafeBoxRule rule) {
        return credentials.passwordHash(rule);
    }

    public Optional<SafeBoxRule> selectBestMatchedRule(Collection<SafeBoxRule> rules, String path) {
        return selectBestMatchedRule(rules, path, null);
    }

    public Optional<SafeBoxRule> selectBestMatchedRule(Collection<SafeBoxRule> rules, String path,
        SafeBoxRuleTargetType targetType) {
        return selectMatchedRules(rules, path, targetType).stream()
            .findFirst()
            .map(MatchedRule::rule);
    }

    public List<MatchedRule> selectMatchedRules(Collection<SafeBoxRule> rules, String path) {
        return selectMatchedRules(rules, path, null);
    }

    public List<MatchedRule> selectMatchedRules(Collection<SafeBoxRule> rules, String path,
        SafeBoxRuleTargetType targetType) {
        if (rules == null || rules.isEmpty() || !StringUtils.hasText(path)) {
            return List.of();
        }
        return rules.stream()
            .map(rule -> toMatchedRule(rule, path, targetType))
            .flatMap(Optional::stream)
            .sorted((left, right) -> compareMatch(right, left))
            .toList();
    }

    public SafeBoxRuleMatchPreview buildMatchPreview(Collection<SafeBoxRule> rules, String input) {
        return buildMatchPreview(rules, input, null);
    }

    public SafeBoxRuleMatchPreview buildMatchPreview(Collection<SafeBoxRule> rules, String input,
        SafeBoxRuleTargetType targetType) {
        var normalizedPath = StringUtils.hasText(input) ? PathPatternMatcher.normalizePath(input) : "";
        var matches = selectMatchedRules(rules, normalizedPath, targetType);
        var previewMatches = java.util.stream.IntStream.range(0, matches.size())
            .mapToObj(index -> toPreviewMatch(matches.get(index), index + 1))
            .toList();
        return new SafeBoxRuleMatchPreview()
            .setInput(input)
            .setNormalizedPath(normalizedPath)
            .setMatched(!previewMatches.isEmpty())
            .setMatches(previewMatches);
    }

    public SafeBoxRule buildCreateRule(SafeBoxRuleRequest request) {
        return buildCreateRule(request, SafeBoxConstants.DEFAULT_TTL_SECONDS);
    }

    private SafeBoxRule buildCreateRule(SafeBoxRuleRequest request, long defaultTtlSeconds) {
        validateForCreate(request);
        var rule = new SafeBoxRule();
        rule.setSpec(toSpec(request, null, defaultTtlSeconds));
        if (rule.getMetadata() == null) {
            rule.setMetadata(new Metadata());
        }
        var extensionName = StringUtils.hasText(request.getName())
            ? request.getName().trim()
            : toExtensionName(request.getDisplayName());
        rule.getMetadata().setGenerateName(SafeBoxConstants.RULE_EXTENSION_NAME_PREFIX);
        rule.getMetadata().setName(extensionName);
        rule.getMetadata().setAnnotations(MetadataUtil.nullSafeAnnotations(rule));
        rule.getMetadata().setLabels(MetadataUtil.nullSafeLabels(rule));

        var now = now();
        rule.getSpec().setCreateTime(now);
        rule.getSpec().setUpdateTime(now);
        return rule;
    }

    public SafeBoxRule buildUpdateRule(SafeBoxRuleRequest request, SafeBoxRule oldRule) {
        return buildUpdateRule(request, oldRule, SafeBoxConstants.DEFAULT_TTL_SECONDS);
    }

    private SafeBoxRule buildUpdateRule(SafeBoxRuleRequest request, SafeBoxRule oldRule, long defaultTtlSeconds) {
        var updatedRule = objectMapper.convertValue(oldRule, SafeBoxRule.class);
        if (updatedRule.getSpec() != null && oldRule.getSpec() != null) {
            updatedRule.getSpec().setPasswordHash(oldRule.getSpec().getPasswordHash());
        }
        updatedRule.setSpec(toSpec(request, updatedRule.getSpec(), defaultTtlSeconds));
        updatedRule.getSpec().setUpdateTime(now());
        return updatedRule;
    }

    private SafeBoxRule.Spec toSpec(SafeBoxRuleRequest request, SafeBoxRule.Spec oldSpec, long defaultTtlSeconds) {
        var spec = oldSpec == null ? new SafeBoxRule.Spec() : oldSpec;
        updateText(request.getDisplayName(), spec::setDisplayName);
        updateNullable(request.getDescription(), spec::setDescription, oldSpec == null);
        updateNullable(request.getTargetType(), spec::setTargetType, oldSpec == null);
        updateNullable(normalizePathPatterns(request.getPathPatterns()), spec::setPathPatterns, oldSpec == null);
        updateNullable(normalizePathPatterns(request.getExcludePathPatterns()), spec::setExcludePathPatterns,
            oldSpec == null);
        updateNullable(request.getEnabled(), spec::setEnabled, oldSpec == null);
        updateNullable(request.getPriority(), spec::setPriority, oldSpec == null);
        updateNullable(request.getTtlSeconds(), spec::setTtlSeconds, oldSpec == null);
        fillDefaults(spec, defaultTtlSeconds);
        validateSpec(spec);
        return spec;
    }

    private void fillDefaults(SafeBoxRule.Spec spec, long defaultTtlSeconds) {
        if (spec.getEnabled() == null) {
            spec.setEnabled(true);
        }
        if (spec.getTargetType() == null) {
            spec.setTargetType(SafeBoxRuleTargetType.ATTACHMENT);
        }
        if (spec.getPriority() == null) {
            spec.setPriority(0);
        }
        if (spec.getTtlSeconds() == null) {
            spec.setTtlSeconds(defaultTtlSeconds);
        }
        validateTtlSeconds(spec.getTtlSeconds());
        if ((spec.getPathPatterns() == null || spec.getPathPatterns().isEmpty())
            && SafeBoxRuleTargetType.SITE.equals(spec.getTargetType())) {
            spec.setPathPatterns(List.of("/**"));
        }
        if (spec.getPathPatterns() == null) {
            spec.setPathPatterns(List.of());
        }
        if (spec.getExcludePathPatterns() == null) {
            spec.setExcludePathPatterns(List.of());
        }
    }

    private Mono<Long> resolveDefaultTtlSeconds(SafeBoxRuleRequest request, SafeBoxRule oldRule) {
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则不能为空"));
        }
        if (request.getTtlSeconds() != null
            || (oldRule != null && oldRule.getSpec() != null && oldRule.getSpec().getTtlSeconds() != null)) {
            return Mono.just(SafeBoxConstants.DEFAULT_TTL_SECONDS);
        }
        return settingFetcher.fetch(SafeBoxSetting.GROUP, SafeBoxSetting.class)
            .defaultIfEmpty(SafeBoxSetting.defaults())
            .map(setting -> setting.getDefaultTtlSeconds() == null
                ? SafeBoxConstants.DEFAULT_TTL_SECONDS : setting.getDefaultTtlSeconds())
            .doOnNext(SafeBoxRuleServiceImpl::validateTtlSeconds);
    }

    private static void validateTtlSeconds(long ttlSeconds) {
        if (ttlSeconds < 60 || ttlSeconds > 604800) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "解锁有效期必须为 60 至 604800 秒");
        }
    }

    private void validateSpec(SafeBoxRule.Spec spec) {
        if (!StringUtils.hasText(spec.getDisplayName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则名称不能为空");
        }
        if (spec.getPathPatterns().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "至少需要配置一个路径模式");
        }
        for (var pattern : spec.getPathPatterns()) {
            var firstSegment = pattern.substring(1).split("/", 2)[0];
            if (SafeBoxRuleTargetType.ATTACHMENT.equals(spec.getTargetType())
                && !firstSegment.isEmpty() && !containsWildcard(firstSegment) && !"upload".equals(firstSegment)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件保护路径必须覆盖 /upload 下的资源");
            }
            if (SafeBoxProtectedPaths.isBuiltInExcludedPath(pathPatternMatcher, pattern)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "保护路径属于内置放行范围：" + pattern);
            }
        }
    }

    private void validateForCreate(SafeBoxRuleRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则不能为空");
        }
        if (!StringUtils.hasText(request.getDisplayName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则名称不能为空");
        }
        var targetType = SafeBoxRuleTargetType.orDefault(request.getTargetType());
        var missingPathPatterns = request.getPathPatterns() == null
            || request.getPathPatterns().stream().noneMatch(StringUtils::hasText);
        if (!SafeBoxRuleTargetType.SITE.equals(targetType) && missingPathPatterns) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "至少需要配置一个路径模式");
        }
        if (!StringUtils.hasText(request.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "访问密码不能为空");
        }
    }

    private Optional<MatchedRule> toMatchedRule(SafeBoxRule rule, String path,
        SafeBoxRuleTargetType targetTypeFilter) {
        if (rule == null || rule.getSpec() == null || Boolean.FALSE.equals(rule.getSpec().getEnabled())) {
            return Optional.empty();
        }
        var targetType = targetType(rule);
        if (targetTypeFilter != null && !targetTypeFilter.equals(targetType)) {
            return Optional.empty();
        }
        if (!SafeBoxProtectedPaths.isProtectedPathForTarget(pathPatternMatcher, targetType, path)
            || SafeBoxProtectedPaths.isExcludedByRule(pathPatternMatcher, rule.getSpec().getExcludePathPatterns(),
                path)) {
            return Optional.empty();
        }
        return pathPatternMatcher.findBestMatch(effectivePathPatterns(rule), path)
            .map(pathMatch -> new MatchedRule(rule, pathMatch));
    }

    private static int compareMatch(MatchedRule left, MatchedRule right) {
        var priorityCompare = Integer.compare(priority(left.rule()), priority(right.rule()));
        if (priorityCompare != 0) {
            return priorityCompare;
        }
        return Integer.compare(left.pathMatch().specificity(), right.pathMatch().specificity());
    }

    private static int priority(SafeBoxRule rule) {
        if (rule.getSpec() == null || rule.getSpec().getPriority() == null) {
            return 0;
        }
        return rule.getSpec().getPriority();
    }

    public static SafeBoxRuleTargetType targetType(SafeBoxRule rule) {
        if (rule == null || rule.getSpec() == null) {
            return SafeBoxRuleTargetType.ATTACHMENT;
        }
        return SafeBoxRuleTargetType.orDefault(rule.getSpec().getTargetType());
    }

    public static List<String> effectivePathPatterns(SafeBoxRule rule) {
        if (rule == null || rule.getSpec() == null) {
            return List.of();
        }
        var pathPatterns = rule.getSpec().getPathPatterns();
        if ((pathPatterns == null || pathPatterns.isEmpty())
            && SafeBoxRuleTargetType.SITE.equals(targetType(rule))) {
            return List.of("/**");
        }
        return pathPatterns == null ? List.of() : pathPatterns;
    }

    private static SafeBoxRuleMatchPreview.Match toPreviewMatch(MatchedRule matchedRule, int rank) {
        var rule = matchedRule.rule();
        var spec = rule.getSpec();
        var ruleName = rule.getMetadata() == null ? null : rule.getMetadata().getName();
        return new SafeBoxRuleMatchPreview.Match()
            .setRank(rank)
            .setFinalHit(rank == 1)
            .setRuleName(ruleName)
            .setDisplayName(spec == null ? null : spec.getDisplayName())
            .setDescription(spec == null ? null : spec.getDescription())
            .setTargetType(targetType(rule))
            .setMatchedPattern(matchedRule.pathMatch().pattern())
            .setSourcePath(sourcePathFromPattern(matchedRule.pathMatch().pattern()))
            .setPriority(priority(rule))
            .setSpecificity(matchedRule.pathMatch().specificity());
    }

    private static String sourcePathFromPattern(String pattern) {
        if (!StringUtils.hasText(pattern)) {
            return "";
        }
        var sourcePath = pattern.endsWith("/**") ? pattern.substring(0, pattern.length() - 3) : pattern;
        return StringUtils.hasText(sourcePath) ? sourcePath : "/";
    }

    private Mono<Void> rejectDuplicatedExactPath(SafeBoxRule rule) {
        if (Boolean.FALSE.equals(rule.getSpec().getEnabled())) {
            return Mono.empty();
        }
        var exactPaths = exactProtectedPaths(rule);
        if (exactPaths.isEmpty()) {
            return Mono.empty();
        }
        return listEnabledRules()
            .flatMap(existingRules -> {
                for (var path : exactPaths) {
                    var exactRule = findExactPathRule(existingRules, rule, path);
                    if (exactRule.isPresent()) {
                        return Mono.error(duplicatedPath(path, exactRule.get()));
                    }
                }
                return Mono.empty();
            });
    }

    private static Optional<SafeBoxRule> findExactPathRule(Collection<SafeBoxRule> rules,
        SafeBoxRule candidate, String path) {
        return rules.stream()
            .filter(rule -> !Objects.equals(rule.getMetadata().getName(), candidate.getMetadata().getName()))
            .filter(rule -> targetType(rule).equals(targetType(candidate)))
            .filter(rule -> exactProtectedPaths(rule).contains(path))
            .findFirst();
    }

    private static List<String> exactProtectedPaths(SafeBoxRule rule) {
        if (rule == null || rule.getSpec() == null || rule.getSpec().getPathPatterns() == null) {
            return List.of();
        }
        return effectivePathPatterns(rule).stream()
            .filter(StringUtils::hasText)
            .map(PathPatternMatcher::normalizePattern)
            .filter(pattern -> !containsWildcard(pattern))
            .distinct()
            .toList();
    }

    private static ResponseStatusException duplicatedPath(String path, SafeBoxRule matchedRule) {
        return new ResponseStatusException(HttpStatus.CONFLICT,
            "保护路径「%s」已有启用规则「%s」命中，通常无需重复创建"
                .formatted(path, ruleDisplayName(matchedRule)));
    }

    private static String ruleDisplayName(SafeBoxRule rule) {
        if (rule == null) {
            return "未知规则";
        }
        if (rule.getSpec() != null && StringUtils.hasText(rule.getSpec().getDisplayName())) {
            return rule.getSpec().getDisplayName();
        }
        if (rule.getMetadata() != null && StringUtils.hasText(rule.getMetadata().getName())) {
            return rule.getMetadata().getName();
        }
        return "未命名规则";
    }

    private static boolean containsWildcard(String pattern) {
        return pattern.indexOf('*') >= 0 || pattern.indexOf('?') >= 0;
    }

    private static List<String> normalizePathPatterns(List<String> pathPatterns) {
        if (pathPatterns == null) {
            return null;
        }
        return pathPatterns.stream()
            .filter(StringUtils::hasText)
            .peek(SafeBoxRuleServiceImpl::validatePathPattern)
            .map(PathPatternMatcher::normalizePattern)
            .distinct()
            .toList();
    }

    private static void validatePathPattern(String pattern) {
        var normalized = pattern.trim();
        if (normalized.contains("://") || normalized.indexOf('#') >= 0 || normalized.indexOf('\\') >= 0
            || normalized.chars().anyMatch(character -> character < 32 || character == 127)
            || java.util.Arrays.stream(normalized.split("/"))
                .anyMatch(segment -> ".".equals(segment) || "..".equals(segment))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "路径模式必须为站内路径，不能包含 URL、片段或跳级路径");
        }
    }

    private Mono<SafeBoxRule> createWithReactive(SafeBoxRule rule) {
        return client.create(toUnstructured(rule))
            .map(unstructured -> objectMapper.convertValue(unstructured, SafeBoxRule.class));
    }

    private Mono<SafeBoxRule> updateWithReactive(SafeBoxRule rule) {
        return client.update(toUnstructured(rule))
            .map(unstructured -> objectMapper.convertValue(unstructured, SafeBoxRule.class));
    }

    private Mono<SafeBoxRule> deleteWithReactive(SafeBoxRule rule) {
        return client.delete(toUnstructured(rule))
            .map(unstructured -> objectMapper.convertValue(unstructured, SafeBoxRule.class));
    }

    private Mono<List<SafeBoxRule>> listEnabledRules() {
        return listAll(enabledListOptions(), SafeBoxRuleQuery.defaultSort())
            .collectList();
    }

    private Unstructured toUnstructured(SafeBoxRule rule) {
        Map<?, ?> extensionMap = objectMapper.convertValue(rule, Map.class);
        return new Unstructured(extensionMap);
    }

    public static ListOptions enabledListOptions() {
        return ListOptions.builder()
            .andQuery(equal("spec.enabled", true))
            .build();
    }

    public static String toExtensionName(String source) {
        return SafeBoxConstants.RULE_EXTENSION_NAME_PREFIX + normalizeName(source);
    }

    public static String normalizeName(String source) {
        if (!StringUtils.hasText(source)) {
            return "rule";
        }
        var normalized = Normalizer.normalize(source, Normalizer.Form.NFKD)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
        return StringUtils.hasText(normalized) ? normalized : "rule";
    }

    private static String now() {
        return LocalDateTime.now().format(DATE_TIME_FORMATTER);
    }

    private static void updateText(String value, java.util.function.Consumer<String> setter) {
        if (StringUtils.hasText(value)) {
            setter.accept(value.trim());
        }
    }

    private static <T> void updateNullable(T value, java.util.function.Consumer<T> setter, boolean required) {
        if (value != null || required) {
            setter.accept(value);
        }
    }

    public record MatchedRule(SafeBoxRule rule, PathPatternMatcher.PathPatternMatch pathMatch) {
    }
}
