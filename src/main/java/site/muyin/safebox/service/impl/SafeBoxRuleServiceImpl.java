package site.muyin.safebox.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import site.muyin.safebox.constant.SafeBoxConstants;
import site.muyin.safebox.model.SafeBoxRuleMatchPreview;
import site.muyin.safebox.model.SafeBoxRuleRequest;
import site.muyin.safebox.query.SafeBoxRuleQuery;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.util.PasswordHash;
import site.muyin.safebox.util.PathPatternMatcher;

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
    private final ObjectMapper objectMapper = Unstructured.OBJECT_MAPPER;

    @Override
    public Mono<SafeBoxRule> create(SafeBoxRuleRequest request) {
        return Mono.fromCallable(() -> buildCreateRule(request))
            .flatMap(rule -> rejectDuplicatedAttachmentPath(rule).thenReturn(rule))
            .flatMap(this::createWithReactive);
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
            .flatMap(oldRule -> Mono.fromCallable(() -> buildUpdateRule(request, oldRule)))
            .flatMap(this::updateWithReactive);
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
        return listEnabledRules()
            .flatMap(rules -> Mono.justOrEmpty(selectBestMatchedRule(rules, path)));
    }

    @Override
    public Mono<SafeBoxRuleMatchPreview> previewMatch(String path) {
        return listEnabledRules()
            .map(rules -> buildMatchPreview(rules, path));
    }

    @Override
    public boolean verifyPassword(SafeBoxRule rule, String rawPassword) {
        return rule != null
            && rule.getSpec() != null
            && PasswordHash.matches(rawPassword, rule.getSpec().getPasswordHash());
    }

    public Optional<SafeBoxRule> selectBestMatchedRule(Collection<SafeBoxRule> rules, String path) {
        return selectMatchedRules(rules, path).stream()
            .findFirst()
            .map(MatchedRule::rule);
    }

    public List<MatchedRule> selectMatchedRules(Collection<SafeBoxRule> rules, String path) {
        if (rules == null || rules.isEmpty() || !StringUtils.hasText(path)) {
            return List.of();
        }
        return rules.stream()
            .map(rule -> toMatchedRule(rule, path))
            .flatMap(Optional::stream)
            .sorted((left, right) -> compareMatch(right, left))
            .toList();
    }

    public SafeBoxRuleMatchPreview buildMatchPreview(Collection<SafeBoxRule> rules, String input) {
        var normalizedPath = StringUtils.hasText(input) ? PathPatternMatcher.normalizePath(input) : "";
        var matches = selectMatchedRules(rules, normalizedPath);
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
        validateForCreate(request);
        var rule = new SafeBoxRule();
        rule.setSpec(toSpec(request, null));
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
        if (oldRule.getSpec() == null) {
            oldRule.setSpec(new SafeBoxRule.Spec());
        }
        oldRule.setSpec(toSpec(request, oldRule.getSpec()));
        oldRule.getSpec().setUpdateTime(now());
        return oldRule;
    }

    private SafeBoxRule.Spec toSpec(SafeBoxRuleRequest request, SafeBoxRule.Spec oldSpec) {
        var spec = oldSpec == null ? new SafeBoxRule.Spec() : oldSpec;
        updateText(request.getDisplayName(), spec::setDisplayName);
        updateNullable(request.getDescription(), spec::setDescription, oldSpec == null);
        updateNullable(normalizePathPatterns(request.getPathPatterns()), spec::setPathPatterns, oldSpec == null);
        updateNullable(request.getEnabled(), spec::setEnabled, oldSpec == null);
        updateNullable(request.getPriority(), spec::setPriority, oldSpec == null);
        updateNullable(request.getTtlSeconds(), spec::setTtlSeconds, oldSpec == null);
        if (StringUtils.hasText(request.getPassword())) {
            spec.setPasswordHash(PasswordHash.create(request.getPassword()));
        }
        fillDefaults(spec);
        return spec;
    }

    private void fillDefaults(SafeBoxRule.Spec spec) {
        if (spec.getEnabled() == null) {
            spec.setEnabled(true);
        }
        if (spec.getPriority() == null) {
            spec.setPriority(0);
        }
        if (spec.getTtlSeconds() == null || spec.getTtlSeconds() < 60) {
            spec.setTtlSeconds(SafeBoxConstants.DEFAULT_TTL_SECONDS);
        }
        if (spec.getPathPatterns() == null) {
            spec.setPathPatterns(List.of());
        }
    }

    private void validateForCreate(SafeBoxRuleRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则不能为空");
        }
        if (!StringUtils.hasText(request.getDisplayName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规则名称不能为空");
        }
        if (request.getPathPatterns() == null || request.getPathPatterns().stream().noneMatch(StringUtils::hasText)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "至少需要配置一个路径模式");
        }
        if (!StringUtils.hasText(request.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "访问密码不能为空");
        }
    }

    private Optional<MatchedRule> toMatchedRule(SafeBoxRule rule, String path) {
        if (rule == null || rule.getSpec() == null || Boolean.FALSE.equals(rule.getSpec().getEnabled())) {
            return Optional.empty();
        }
        return pathPatternMatcher.findBestMatch(rule.getSpec().getPathPatterns(), path)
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

    private Mono<Void> rejectDuplicatedAttachmentPath(SafeBoxRule rule) {
        var attachmentPaths = attachmentPaths(rule);
        if (attachmentPaths.isEmpty()) {
            return Mono.empty();
        }
        return listEnabledRules()
            .flatMap(existingRules -> {
                for (var path : attachmentPaths) {
                    var exactRule = findExactAttachmentPathRule(existingRules, path);
                    if (exactRule.isPresent()) {
                        return Mono.error(duplicatedAttachmentPath(path, exactRule.get()));
                    }
                }
                return Mono.empty();
            });
    }

    private static Optional<SafeBoxRule> findExactAttachmentPathRule(Collection<SafeBoxRule> rules, String path) {
        return rules.stream()
            .filter(rule -> attachmentPaths(rule).contains(path))
            .findFirst();
    }

    private static List<String> attachmentPaths(SafeBoxRule rule) {
        if (rule == null || rule.getSpec() == null || rule.getSpec().getPathPatterns() == null) {
            return List.of();
        }
        return rule.getSpec().getPathPatterns().stream()
            .filter(StringUtils::hasText)
            .map(PathPatternMatcher::normalizePattern)
            .filter(pattern -> !containsWildcard(pattern))
            .distinct()
            .toList();
    }

    private static ResponseStatusException duplicatedAttachmentPath(String path, SafeBoxRule matchedRule) {
        return new ResponseStatusException(HttpStatus.CONFLICT,
            "附件路径「%s」已有启用规则「%s」命中，通常无需重复创建"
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
            .map(PathPatternMatcher::normalizePattern)
            .distinct()
            .toList();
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
