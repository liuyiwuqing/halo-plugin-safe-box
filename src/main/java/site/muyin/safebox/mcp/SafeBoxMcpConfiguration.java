package site.muyin.safebox.mcp;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import site.muyin.safebox.service.SafeBoxGrantService;
import site.muyin.safebox.service.SafeBoxRuleService;

/** API 只在 mcp-server 可用时由插件依赖类加载器提供。Provider 本身不能使用组件扫描。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "run.halo.mcpserver.api.McpToolProvider")
public class SafeBoxMcpConfiguration {
    @Bean
    McpToolSupport safeBoxMcpToolSupport() {
        return new McpToolSupport();
    }

    @Bean
    SafeBoxMcpToolProvider safeBoxMcpToolProvider(McpToolSupport support, SafeBoxRuleService rules,
                                                  SafeBoxGrantService grants) {
        return new SafeBoxMcpToolProvider(support, rules, grants);
    }
}
