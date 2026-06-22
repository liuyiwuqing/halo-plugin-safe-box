package site.muyin.safebox.util;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PathPatternMatcherTest {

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
}
