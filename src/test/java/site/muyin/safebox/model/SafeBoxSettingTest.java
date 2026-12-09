package site.muyin.safebox.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static site.muyin.safebox.constant.SafeBoxConstants.DEFAULT_TTL_SECONDS;
import static site.muyin.safebox.constant.SafeBoxConstants.DEFAULT_URL_PWD_KEY;

class SafeBoxSettingTest {

    @Test
    void generalDefaultsShouldBeApplied() {
        var setting = SafeBoxSetting.defaults();

        assertThat(setting.enabledOrDefault()).isTrue();
        assertThat(setting.defaultTtlSecondsOrDefault()).isEqualTo(DEFAULT_TTL_SECONDS);
        assertThat(new SafeBoxSetting().enabledOrDefault()).isTrue();
        assertThat(new SafeBoxSetting().defaultTtlSecondsOrDefault()).isEqualTo(DEFAULT_TTL_SECONDS);
    }

    @Test
    void skipAuthDefaultsToBothModesOff() {
        var defaults = SafeBoxSkipAuthSetting.defaults();
        assertThat(defaults.permissionModeOrDefault()).isFalse();
        assertThat(defaults.roleModeOrDefault()).isFalse();
        assertThat(defaults.rolesOrDefault()).isEmpty();

        var empty = new SafeBoxSkipAuthSetting();
        assertThat(empty.permissionModeOrDefault()).isFalse();
        assertThat(empty.roleModeOrDefault()).isFalse();
        assertThat(empty.rolesOrDefault()).isEmpty();
    }

    @Test
    void urlPwdDefaultsToDisabled() {
        var setting = SafeBoxUrlPwdSetting.defaults();

        assertThat(setting.enabledOrDefault()).isFalse();
        assertThat(setting.keyOrDefault()).isEqualTo(DEFAULT_URL_PWD_KEY);
        assertThat(new SafeBoxUrlPwdSetting().enabledOrDefault()).isFalse();
        assertThat(new SafeBoxUrlPwdSetting().keyOrDefault()).isEqualTo(DEFAULT_URL_PWD_KEY);
        assertThat(new SafeBoxUrlPwdSetting().setUrlPwdParam("k").keyOrDefault()).isEqualTo("k");
    }
}
