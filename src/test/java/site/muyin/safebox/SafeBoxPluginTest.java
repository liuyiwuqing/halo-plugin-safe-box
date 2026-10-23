package site.muyin.safebox;

import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;
import run.halo.app.plugin.PluginContext;
import site.muyin.safebox.scheme.SafeBoxRule;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class SafeBoxPluginTest {

    @Mock
    PluginContext context;

    @Mock
    SchemeManager schemeManager;

    SafeBoxPlugin plugin;

    @BeforeEach
    void setUp() {
        plugin = new SafeBoxPlugin(context, schemeManager);
    }

    @Test
    void startShouldRegisterSafeBoxRuleScheme() {
        plugin.start();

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
