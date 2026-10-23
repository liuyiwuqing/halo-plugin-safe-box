package site.muyin.safebox.util;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PathPatternMatcherTest {
    @Test
    void wildcardsShouldConsumeCompleteEncodedCharacters() {
        var matcher = new PathPatternMatcher();

        assertThat(matcher.matches("/private/*F", "/private/file%3F")).isFalse();
        assertThat(matcher.matches("/private/**F", "/private/file%3F")).isFalse();
        assertThat(matcher.matches("/private/??", "/private/%C3%A9")).isFalse();
        assertThat(matcher.matches("/private/?", "/private/%C3%A9")).isTrue();
        assertThat(matcher.matches("/private/*F", "/private/%C3%A9F")).isTrue();
        assertThat(matcher.matches("/private/??", "/private/%C3%A9%C3%A9")).isTrue();
        assertThat(matcher.matches("/private/?", "/private/%F0%9F%98%80")).isTrue();
        assertThat(matcher.matches("/private/??", "/private/%F0%9F%98%80")).isFalse();
    }


    private final PathPatternMatcher matcher = new PathPatternMatcher();

    @Test
    void matchesShouldSupportDoubleStarAttachmentPath() {
        assertThat(matcher.matches("/upload/**", "/upload/2026/06/file.png")).isTrue();
        assertThat(matcher.matches("/uploads/**", "/upload/2026/06/file.png")).isFalse();
    }

    @Test
    void matchesShouldTreatPlainRouteAsAttachmentSubtree() {
        assertThat(matcher.matches("/upload/private", "/upload/private/report.pdf")).isTrue();
        assertThat(matcher.matches("/upload/private", "/upload/private/reports/2026.pdf")).isTrue();
        assertThat(matcher.matches("/upload/private", "/upload/private-assets/report.pdf")).isFalse();
    }

    @Test
    void matchesShouldNormalizeRouteSeparators() {
        assertThat(matcher.matches("upload/private/", "/upload/private")).isTrue();
        assertThat(matcher.matches("/upload/private/**", "/upload/private")).isTrue();
    }

    @Test
    void matchesShouldSupportSingleSegmentWildcard() {
        assertThat(matcher.matches("/upload/*/avatar.png", "/upload/user/avatar.png")).isTrue();
        assertThat(matcher.matches("/upload/*/avatar.png", "/upload/user/raw/avatar.png")).isFalse();
    }

    @Test
    void trailingDoubleStarShouldKeepWildcardsInParentSegments() {
        assertThat(matcher.matches("/upload/*/private/**", "/upload/alice/private")).isTrue();
        assertThat(matcher.matches("/upload/*/private/**", "/upload/alice/private/report.pdf")).isTrue();
        assertThat(matcher.matches("/upload/user?/private/**", "/upload/user1/private/report.pdf")).isTrue();
        assertThat(matcher.matches("/upload/*/private/**", "/upload/alice/team/private/report.pdf")).isFalse();
        assertThat(matcher.matches("/upload/user?/private/**", "/upload/user12/private/report.pdf")).isFalse();
        assertThat(matcher.matches("/upload/**/private/**", "/upload/private/report.pdf")).isTrue();
        assertThat(matcher.matches("/upload/**/private/**", "/upload/alice/team/private/report.pdf")).isTrue();
    }

    @Test
    void matchesAnyShouldIgnoreBlankPatterns() {
        assertThat(matcher.matchesAny(List.of("", " /uploads/** "), "/uploads/a.png")).isTrue();
    }

    @Test
    void findBestMatchShouldPreferDeeperAttachmentRoute() {
        var match = matcher.findBestMatch(
            List.of("/upload/private", "/upload/private/reports"),
            "/upload/private/reports/2026.pdf"
        );

        assertThat(match).isPresent();
        assertThat(match.get().pattern()).isEqualTo("/upload/private/reports");
    }

    @Test
    void matchingShouldUseDecodedSegmentsWithoutMatrixParameters() {
        assertThat(matcher.matches("/private", "/%70rivate/report.pdf")).isTrue();
        assertThat(matcher.matches("/private", "/private;lang=en/report.pdf")).isTrue();
        assertThat(matcher.matches("/%70rivate", "/private/report.pdf")).isTrue();
        assertThat(matcher.matches("/private;lang=en", "/private/report.pdf")).isTrue();
    }

    @Test
    void normalizationShouldBeIdempotentAndRetainLiteralReservedCharacters() {
        var path = "/%70rivate;lang=en/a%3fb%23c%252Fd%2fe%3bf%2ag?download=1";
        var canonical = PathPatternMatcher.normalizePath(path);

        assertThat(canonical).isEqualTo("/private/a%3Fb%23c%252Fd%2Fe%3Bf%2Ag");
        assertThat(PathPatternMatcher.normalizePath(canonical)).isEqualTo(canonical);
        assertThat(matcher.matches("/private/a%3Fb", "/private/a%3fb")).isTrue();
        assertThat(matcher.matches("/private/a%3Fb", "/private/axb")).isFalse();
        assertThat(matcher.matches("/private/a%2Ab", "/private/a*b")).isTrue();
        assertThat(matcher.matches("/private/a%2Ab", "/private/axb")).isFalse();
    }

    @Test
    void normalizationShouldKeepEncodedSeparatorsInsideTheirOriginalSegment() {
        assertThat(matcher.matches("/private/a", "/private/a%2Fb")).isFalse();
        assertThat(matcher.matches("/private/a%2Fb", "/private/a/b")).isFalse();
        assertThat(matcher.matches("/private/*", "/private/a%2Fb")).isTrue();
        assertThat(matcher.matches("/private/a%252Fb", "/private/a%2Fb")).isFalse();
    }

    @Test
    void questionWildcardShouldMatchOneDecodedCharacterWithoutBecomingAQuery() {
        assertThat(matcher.matches("/private/file?.pdf", "/private/file1.pdf")).isTrue();
        assertThat(matcher.matches("/private/file?.pdf", "/private/file%3F.pdf")).isTrue();
        assertThat(matcher.matches("/private/file?.pdf", "/private/file%E6%96%87.pdf")).isTrue();
        assertThat(matcher.matches("/private/file?.pdf", "/private/file%E6%96%87%E6%A1%A3.pdf")).isFalse();
        assertThat(PathPatternMatcher.normalizePattern("/private/file?.pdf"))
            .isEqualTo("/private/file?.pdf");
    }
}
