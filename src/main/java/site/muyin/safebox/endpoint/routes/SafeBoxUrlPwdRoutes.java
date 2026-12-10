package site.muyin.safebox.endpoint.routes;

import static site.muyin.safebox.endpoint.SafeBoxConsoleEndpoint.CONSOLE_TAG;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springdoc.webflux.core.fn.SpringdocRouteBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import run.halo.app.plugin.ReactiveSettingFetcher;
import site.muyin.safebox.model.SafeBoxUrlPwdConfig;
import site.muyin.safebox.model.SafeBoxUrlPwdCreated;
import site.muyin.safebox.model.SafeBoxUrlPwdRequest;
import site.muyin.safebox.model.SafeBoxUrlPwdSetting;
import site.muyin.safebox.service.SafeBoxRuleService;
import site.muyin.safebox.service.SafeBoxUrlPwdService;
import site.muyin.safebox.util.SafeBoxUrls;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.content.Builder.contentBuilder;
import static org.springdoc.core.fn.builders.requestbody.Builder.requestBodyBuilder;
import org.springdoc.core.fn.builders.schema.Builder;

/**
 * 生成非明文 URL 密码的控制台路由。
 */
@Component
@RequiredArgsConstructor
public class SafeBoxUrlPwdRoutes {

    private final SafeBoxRuleService safeBoxRuleService;
    private final SafeBoxUrlPwdService urlPwdService;
    private final ReactiveSettingFetcher settingFetcher;

    public RouterFunction<ServerResponse> consoleRoutes() {
        return SpringdocRouteBuilder.route()
            .GET("/config", this::config,
                builder -> builder.operationId("safebox-url-pwd-config").description("查询 URL 密码模式是否启用").tag(CONSOLE_TAG)
                    .response(responseBuilder().implementation(SafeBoxUrlPwdConfig.class)))
            .POST("/create", this::create,
                builder -> builder.operationId("safebox-url-pwd-create").description("生成非明文 URL 密码").tag(CONSOLE_TAG)
                    .requestBody(requestBodyBuilder().required(true)
                        .content(contentBuilder().mediaType(MediaType.APPLICATION_JSON_VALUE)
                            .schema(Builder.schemaBuilder().implementation(SafeBoxUrlPwdRequest.class))))
                    .response(responseBuilder().implementation(SafeBoxUrlPwdCreated.class)))
            .build();
    }

    private Mono<ServerResponse> config(ServerRequest request) {
        return settingFetcher.fetch(SafeBoxUrlPwdSetting.GROUP, SafeBoxUrlPwdSetting.class)
            .defaultIfEmpty(SafeBoxUrlPwdSetting.defaults())
            .flatMap(setting -> ServerResponse.ok()
                .bodyValue(new SafeBoxUrlPwdConfig().setEnabled(setting.enabledOrDefault())));
    }

    private Mono<ServerResponse> create(ServerRequest request) {
        return request.bodyToMono(SafeBoxUrlPwdRequest.class).flatMap(body -> {
            if (!StringUtils.hasText(body.getPath())) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "资源路径不能为空"));
            }
            var location = SafeBoxUrls.protectedLocation(body.getPath());
            return safeBoxRuleService.findMatchedRule(location.getRawPath())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "没有匹配的保险箱规则")))
                .flatMap(rule -> {
                    var ruleName = rule.getMetadata().getName();
                    var configuredVersion = rule.getSpec().getAccessVersion();
                    var accessVersion = configuredVersion == null || configuredVersion.isBlank()
                        ? "legacy" : configuredVersion;
                    Mono<String> tokenMono = safeBoxRuleService.passwordHash(rule)
                        .flatMap(hash -> urlPwdService.issue(ruleName, hash, accessVersion))
                        // 密钥读不到就签不出凭据，给出可操作的提示而不是裸 500。
                        .onErrorMap(error -> error instanceof ResponseStatusException ? error
                            : new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                "URL 密码签名密钥不可用，请检查插件设置中的签名密钥", error));
                    return tokenMono.flatMap(token ->
                        settingFetcher.fetch(SafeBoxUrlPwdSetting.GROUP, SafeBoxUrlPwdSetting.class)
                            .defaultIfEmpty(SafeBoxUrlPwdSetting.defaults())
                            .map(setting -> {
                                var separator = location.getRawQuery() == null ? "?" : "&";
                                var localUrl = location + separator + setting.keyOrDefault() + "="
                                    + URLEncoder.encode(token, StandardCharsets.UTF_8);
                                var url = SafeBoxUrls.absoluteUrl(request.uri(), localUrl);
                                return new SafeBoxUrlPwdCreated().setToken(token).setUrl(url);
                            })
                            .flatMap(created -> ServerResponse.ok().bodyValue(created)));
                });
        });
    }
}
