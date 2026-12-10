package site.muyin.safebox;

import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;
import run.halo.app.plugin.PluginContext;
import site.muyin.safebox.scheme.SafeBoxRule;
import site.muyin.safebox.service.SafeBoxUrlPwdService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class SafeBoxPluginTest {

    @Mock
    PluginContext context;

    @Mock
    SchemeManager schemeManager;

    @Mock
    SafeBoxUrlPwdService urlPwdService;

    SafeBoxPlugin plugin;

    @BeforeEach
    void setUp() {
        plugin = new SafeBoxPlugin(context, schemeManager, urlPwdService);
    }

    @Test
    void startShouldRegisterSafeBoxRuleScheme() {
        when(urlPwdService.initialize()).thenReturn(Mono.empty());
        plugin.start();

        verify(schemeManager).register(
            eq(SafeBoxRule.class),
            ArgumentMatchers.<Consumer<IndexSpecs<SafeBoxRule>>>any()
        );
    }

    @Test
    void startShouldNotFailWhenKeyInitializationFails() {
        when(urlPwdService.initialize())
            .thenReturn(Mono.error(new IllegalStateException("配置写入失败")));

        plugin.start();

        // 密钥初始化失败只记日志，注册与启动流程必须照常走完。
        verify(schemeManager).register(
            eq(SafeBoxRule.class),
            ArgumentMatchers.<Consumer<IndexSpecs<SafeBoxRule>>>any()
        );
    }

    @Test
    void stopShouldUnregisterSafeBoxRuleScheme() {
        plugin.stop();

        verify(schemeManager, org.mockito.Mockito.times(2)).unregister(any(Scheme.class));
    }
}
