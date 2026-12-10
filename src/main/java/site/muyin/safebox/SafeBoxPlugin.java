package site.muyin.safebox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;
import run.halo.app.plugin.BasePlugin;
import run.halo.app.plugin.PluginContext;
import site.muyin.safebox.model.SafeBoxRuleTargetType;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxUrlPwdService;

/**
 * 保险箱插件入口。
 *
 * @author Lywq
 * @since 1.0.0
 */
@Slf4j
@Component
public class SafeBoxPlugin extends BasePlugin {

    private final SchemeManager schemeManager;

    private final SafeBoxUrlPwdService urlPwdService;

    public SafeBoxPlugin(PluginContext pluginContext, SchemeManager schemeManager,
        SafeBoxUrlPwdService urlPwdService) {
        super(pluginContext);
        this.schemeManager = schemeManager;
        this.urlPwdService = urlPwdService;
    }

    @Override
    public void start() {
        // 签名密钥首次启动时生成并写入插件配置，让它在设置页可见。
        // 这里不阻塞插件启动，也不因失败中断：写失败只会让密钥暂时缺失，
        // 首次签发免密链接时会自动补一次初始化（见 SafeBoxUrlPwdService#ensureInitialized）。
        urlPwdService.initialize()
            .subscribe(ignored -> {
            }, error -> log.error("URL 密码签名密钥初始化失败，将在首次签发链接时重试", error));
        schemeManager.register(SafeBoxRule.class, indexSpecs -> {
            indexSpecs.add(IndexSpecs.<SafeBoxRule, String>single("spec.displayName", String.class)
                .indexFunc(rule -> rule.getSpec() == null ? null : rule.getSpec().getDisplayName()));
            indexSpecs.add(IndexSpecs.<SafeBoxRule, Boolean>single("spec.enabled", Boolean.class)
                .indexFunc(rule -> rule.getSpec() == null ? null : rule.getSpec().getEnabled()));
            indexSpecs.add(IndexSpecs.<SafeBoxRule, String>single("spec.targetType", String.class)
                .indexFunc(rule -> rule.getSpec() == null
                    ? SafeBoxRuleTargetType.ATTACHMENT.name()
                    : SafeBoxRuleTargetType.orDefault(rule.getSpec().getTargetType()).name()));
            indexSpecs.add(IndexSpecs.<SafeBoxRule, Integer>single("spec.priority", Integer.class)
                .indexFunc(rule -> rule.getSpec() == null ? null : rule.getSpec().getPriority()));
        });
        schemeManager.register(site.muyin.safebox.scheme.SafeBoxGrant.class, indexSpecs -> {
            indexSpecs.add(IndexSpecs.<site.muyin.safebox.scheme.SafeBoxGrant, String>single("spec.ruleName", String.class)
                .indexFunc(grant -> grant.getSpec() == null ? null : grant.getSpec().getRuleName()));
        });
        log.info("SafeBox plugin started.");
    }

    @Override
    public void stop() {
        schemeManager.unregister(Scheme.buildFromType(SafeBoxRule.class));
        schemeManager.unregister(Scheme.buildFromType(site.muyin.safebox.scheme.SafeBoxGrant.class));
        log.info("SafeBox plugin stopped.");
    }
}
