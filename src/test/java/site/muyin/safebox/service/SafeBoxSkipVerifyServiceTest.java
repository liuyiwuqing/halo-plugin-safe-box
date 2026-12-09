package site.muyin.safebox.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import reactor.core.publisher.Flux;
import run.halo.app.core.extension.Role;
import run.halo.app.core.user.service.RoleService;
import run.halo.app.extension.Metadata;
import site.muyin.safebox.model.SafeBoxSkipAuthSetting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

class SafeBoxSkipVerifyServiceTest {

    @Test
    void exactPermissionShouldGrantSkipInPermissionMode() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("editor"));
        Mockito.when(roleService.listPermissions(Set.of("editor")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_ANNO,
                "[\"plugin:safebox:rule:view\",\"plugin:safebox:skip-password-verify\"]")));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isTrue();
    }

    @Test
    void wildcardPermissionShouldGrantSkipForSuperAdmin() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("admin")).thenReturn(Flux.just("super-role"));
        Mockito.when(roleService.listPermissions(Set.of("super-role")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_ANNO, "[\"*\"]")));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("admin", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isTrue();
    }

    @Test
    void aggregatedPermissionShouldGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("editor"));
        Mockito.when(roleService.listPermissions(Set.of("editor")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_AGGREGATED_ANNO,
                "[\"plugin:safebox:skip-password-verify\"]")));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isTrue();
    }

    @Test
    void unrelatedPermissionShouldNotGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("bob")).thenReturn(Flux.just("guest"));
        Mockito.when(roleService.listPermissions(Set.of("guest")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_ANNO, "[\"plugin:safebox:rule:view\"]")));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("bob", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isFalse();
    }

    @Test
    void allModesOffShouldNeverGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        var setting = new SafeBoxSkipAuthSetting();

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("admin", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isFalse();
        verifyNoInteractions(roleService);
    }

    @Test
    void selectedRoleShouldGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("editor", "guest"));
        var setting = new SafeBoxSkipAuthSetting().setRoleMode(true).setRoles(List.of("editor"));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isTrue();
    }

    @Test
    void anySelectedRoleShouldGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("editor"));
        var setting = new SafeBoxSkipAuthSetting()
            .setRoleMode(true)
            .setRoles(List.of("author", "editor"));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isTrue();
    }

    @Test
    void unmatchedRoleShouldNotGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("bob")).thenReturn(Flux.just("guest"));
        var setting = new SafeBoxSkipAuthSetting().setRoleMode(true).setRoles(List.of("editor"));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("bob", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isFalse();
    }

    @Test
    void roleModeWithoutSelectedRoleShouldNotGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        var setting = new SafeBoxSkipAuthSetting().setRoleMode(true);

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isFalse();
        verifyNoInteractions(roleService);
    }

    @Test
    void modesAreIndependentPermissionModeStillGrantsWhenRoleDoesNotMatch() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("guest"));
        Mockito.when(roleService.listPermissions(Set.of("guest")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_ANNO,
                "[\"plugin:safebox:skip-password-verify\"]")));
        var setting = new SafeBoxSkipAuthSetting()
            .setPermissionMode(true)
            .setRoleMode(true)
            .setRoles(List.of("editor"));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isTrue();
    }

    @Test
    void modesAreIndependentRoleModeStillGrantsWhenPermissionDoesNotMatch() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("alice")).thenReturn(Flux.just("editor"));
        Mockito.when(roleService.listPermissions(Set.of("editor")))
            .thenReturn(Flux.just(role(Role.UI_PERMISSIONS_ANNO, "[]")));
        var setting = new SafeBoxSkipAuthSetting()
            .setPermissionMode(true)
            .setRoleMode(true)
            .setRoles(List.of("editor"));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("alice", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService), setting);

        assertThat(allowed).isTrue();
    }

    @Test
    void anonymousShouldNeverGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser",
            List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));

        var allowed = authenticate(anonymous, new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isFalse();
        verifyNoInteractions(roleService);
    }

    @Test
    void missingPermissionAnnotationShouldNotGrantSkip() {
        var roleService = Mockito.mock(RoleService.class);
        Mockito.when(roleService.getRolesByUsername("bob")).thenReturn(Flux.just("guest"));
        Mockito.when(roleService.listPermissions(Set.of("guest")))
            .thenReturn(Flux.just(new Role()));

        var allowed = authenticate(new UsernamePasswordAuthenticationToken("bob", "pw", List.of()),
            new SafeBoxSkipVerifyService(roleService),
            new SafeBoxSkipAuthSetting().setPermissionMode(true));

        assertThat(allowed).isFalse();
    }

    private static boolean authenticate(Authentication authentication, SafeBoxSkipVerifyService service,
        SafeBoxSkipAuthSetting setting) {
        var name = authentication instanceof AnonymousAuthenticationToken ? "" : authentication.getName();
        return Boolean.TRUE.equals(service.canSkipPasswordVerify(setting, name).block());
    }

    private static Role role(String annotationKey, String annotationValue) {
        var role = new Role();
        var metadata = new Metadata();
        metadata.setAnnotations(Map.of(annotationKey, annotationValue));
        role.setMetadata(metadata);
        return role;
    }
}
