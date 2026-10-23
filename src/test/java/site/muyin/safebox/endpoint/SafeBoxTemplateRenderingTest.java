package site.muyin.safebox.endpoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the real Thymeleaf parser and dialect against the packaged templates. */
class SafeBoxTemplateRenderingTest {
    private static final String PATH = "/private/report.pdf?name=\"quoted\"&download=1";
    private static final String ESCAPED_PATH = "/private/report.pdf?name=&quot;quoted&quot;&amp;download=1";

    @Test
    void unlockTemplateShouldRenderPasswordCodeAndLogoutFormsWithEscapedReturnPath() throws IOException {
        var model = unlockModel();
        model.put("displayName", "<script>alert(1)</script>");
        model.put("description", "内部资料 <img src=x onerror=alert(1)>");

        var html = render("safebox-unlock", model);

        assertThat(html)
            .contains("method=\"post\" action=\"/apis/public.safebox.muyin.site/v1alpha1/unlock\"")
            .contains("method=\"post\" action=\"/apis/public.safebox.muyin.site/v1alpha1/grants/code/exchange\"")
            .contains("method=\"post\" action=\"/apis/public.safebox.muyin.site/v1alpha1/logout\"")
            .contains("name=\"password\" type=\"password\"")
            .contains("name=\"code\"")
            .contains("name=\"path\" value=\"" + ESCAPED_PATH + "\"")
            .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
            .contains("内部资料 &lt;img src=x onerror=alert(1)&gt;")
            .doesNotContain("<script>", "<img src=x", "class=\"safebox-unlock__error\"", "th:value=", "th:action=");
        assertThat(html.split("name=\"path\" value=\"" + java.util.regex.Pattern.quote(ESCAPED_PATH) + "\"", -1))
            .hasSize(4);
    }

    @Test
    void unlockTemplateShouldOnlyRenderProvidedErrorAndEscapeIt() throws IOException {
        var model = unlockModel();
        model.put("error", "密码错误 <script>alert(1)</script>");

        var html = render("safebox-unlock", model);

        assertThat(html).contains("class=\"safebox-unlock__error\"")
            .contains("密码错误 &lt;script&gt;alert(1)&lt;/script&gt;")
            .doesNotContain("<script>", "th:if=");
    }

    @Test
    void shareTemplateShouldRenderOnlyConfirmationFieldsAndEscapeTheirValues() throws IOException {
        var model = shareModel(false);
        model.put("path", "/private/<script>alert(1)</script>?name=\"quoted\"&download=1");
        model.put("token", "credential\" autofocus onfocus=\"alert(1)");

        var html = render("safebox-share", model);

        assertThat(html)
            .contains("method=\"post\" action=\"/apis/public.safebox.muyin.site/v1alpha1/grants/share/exchange\"")
            .contains("name=\"name\" value=\"grant-name\"")
            .contains("name=\"token\" value=\"credential&quot; autofocus onfocus=&quot;alert(1)\"")
            .contains("name=\"path\" value=\"/private/&lt;script&gt;alert(1)&lt;/script&gt;?name=&quot;quoted&quot;&amp;download=1\"")
            .contains("2026-10-14T08:00:00Z")
            .contains("name=\"referrer\" content=\"no-referrer\"")
            .doesNotContain("<script>", " autofocus onfocus=\"", "本次授权也包含该路径下的子资源。", "th:value=", "th:action=");
    }

    @Test
    void shareTemplateShouldExplainSubtreeScopeOnlyWhenGranted() throws IOException {
        var html = render("safebox-share", shareModel(true));

        assertThat(html).contains("本次授权也包含该路径下的子资源。")
            .contains("<code>/private/report.pdf?name=&quot;quoted&quot;&amp;download=1</code>")
            .doesNotContain("th:if=");
    }

    private static String render(String template, Map<String, Object> model) throws IOException {
        var resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCacheable(false);
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        try (var input = new ClassPathResource("templates/" + template + ".html").getInputStream()) {
            var source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            return engine.process(source, new Context(Locale.SIMPLIFIED_CHINESE, model));
        }
    }

    private static Map<String, Object> unlockModel() {
        var model = new HashMap<String, Object>();
        model.put("displayName", "内部资料");
        model.put("description", "请输入访问密码");
        model.put("path", PATH);
        model.put("unlockAction", "/apis/public.safebox.muyin.site/v1alpha1/unlock");
        model.put("error", null);
        return model;
    }

    private static Map<String, Object> shareModel(boolean includeChildren) {
        return new HashMap<>(Map.of(
            "name", "grant-name", "token", "one-time-credential", "path", PATH,
            "includeChildren", includeChildren, "expiresAt", "2026-10-14T08:00:00Z",
            "exchangeAction", "/apis/public.safebox.muyin.site/v1alpha1/grants/share/exchange"));
    }
}
