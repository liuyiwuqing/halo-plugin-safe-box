package site.muyin.safebox.util;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeBoxUrlsTest {

    @Test
    void protectedLocationShouldKeepQueryAndDropExternalAuthorityAndFragment() {
        var location = SafeBoxUrls.protectedLocation(
            "https://example.com/private/report.pdf?download=1&name=A%2BB#preview");

        assertThat(location.toString()).isEqualTo("/private/report.pdf?download=1&name=A%2BB");
        assertThat(location.getRawAuthority()).isNull();
        assertThat(location.getScheme()).isNull();
    }

    @Test
    void unlockLocationShouldPreserveQueryAsOneFormDecodedParameter() {
        var target = "/private?q=a+b&filter=a%26b";
        var query = SafeBoxUrls.unlockPageLocation(target).getRawQuery();

        assertThat(URLDecoder.decode(query.substring("path=".length()), StandardCharsets.UTF_8))
            .isEqualTo(target);
    }

    @Test
    void protectedLocationShouldPreserveRawEncodingAndMatrixParameters() {
        var target = "/%70rivate;lang=en/report%2Bfinal.pdf?download=1&name=A+B";

        assertThat(SafeBoxUrls.protectedLocation(target).toString()).isEqualTo(target);
        assertThat(SafeBoxUrls.protectedLocation("https://example.com//private/report.pdf").toString())
            .isEqualTo("/private/report.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "javascript:alert(1)", "/\\evil.example/private", "/private%5cevil", "/private?x=%0d%0aLocation:bad"
    })
    void protectedLocationShouldRejectUnsafeRedirectValues(String value) {
        assertThatThrownBy(() -> SafeBoxUrls.protectedLocation(value))
            .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void protocolRelativeInputShouldRemainASameSiteRedirect() {
        assertThat(SafeBoxUrls.protectedLocation("//evil.example/private?q=1").toString())
            .isEqualTo("/private?q=1");
    }

    @Test
    void absoluteUrlShouldPrependRequestSchemeAndHost() {
        assertThat(SafeBoxUrls.absoluteUrl(
            java.net.URI.create("https://example.com:8443/console"), "/private?pwd=token"))
            .isEqualTo("https://example.com:8443/private?pwd=token");
        assertThat(SafeBoxUrls.absoluteUrl(
            java.net.URI.create("http://localhost:8091/console"), "private?pwd=token"))
            .isEqualTo("http://localhost:8091/private?pwd=token");
    }

    @Test
    void stripQueryParamShouldRemoveOnlyMatchingKey() {
        assertThat(SafeBoxUrls.stripQueryParam("/private", "pwd=secret&page=2&pwd=other", "pwd"))
            .isEqualTo("/private?page=2");
        assertThat(SafeBoxUrls.stripQueryParam("/private", "p%77d=secret&page=2", "pwd"))
            .isEqualTo("/private?page=2");
        assertThat(SafeBoxUrls.stripQueryParam("/private", null, "pwd"))
            .isEqualTo("/private");
        assertThat(SafeBoxUrls.stripQueryParam("/private", "pwd=secret", "pwd"))
            .isEqualTo("/private");
    }
}
