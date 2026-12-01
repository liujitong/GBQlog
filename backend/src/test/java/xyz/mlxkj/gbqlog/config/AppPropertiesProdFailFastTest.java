package xyz.mlxkj.gbqlog.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-8：生产 profile 下沿用仓库默认的公开链接密钥必须拒绝启动。
 */
class AppPropertiesProdFailFastTest {

    private AppProperties props(String profile, String secret) {
        AppProperties p = new AppProperties();
        MockEnvironment env = new MockEnvironment();
        if (profile != null) {
            env.setActiveProfiles(profile);
        }
        p.setEnvironment(env);
        if (secret != null) {
            p.setQsoTokenSecret(secret);
        }
        return p;
    }

    @Test
    @DisplayName("prod + 仓库默认密钥 → 启动失败，且提示可定位")
    void prodWithDefaultSecretFails() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> props("prod", AppProperties.DEFAULT_QSO_TOKEN_SECRET)
                        .rejectDefaultQsoTokenSecretInProd());
        assertTrue(e.getMessage().contains("FAIL-FAST"), "日志里要有可 grep 的 fail-fast 关键字：" + e.getMessage());
        assertTrue(e.getMessage().contains("GBQLOG_QSO_TOKEN_SECRET"), "要指明怎么修：" + e.getMessage());
    }

    @Test
    @DisplayName("prod + 空/占位密钥同样拒绝启动")
    void prodWithBlankOrPlaceholderSecretFails() {
        assertThrows(IllegalStateException.class,
                () -> props("prod", "").rejectDefaultQsoTokenSecretInProd());
        assertThrows(IllegalStateException.class,
                () -> props("prod", "change-me").rejectDefaultQsoTokenSecretInProd());
        assertThrows(IllegalStateException.class,
                () -> props("prod", "Change-This-Qso-Token-Secret-In-Production")
                        .rejectDefaultQsoTokenSecretInProd());
    }

    @Test
    @DisplayName("prod + 自定义密钥 / dev + 默认密钥 都正常启动")
    void customSecretOrDevProfilePasses() {
        assertDoesNotThrow(() -> props("prod", "a-very-random-secret-9f3a1c7e")
                .rejectDefaultQsoTokenSecretInProd());
        assertDoesNotThrow(() -> props("dev", AppProperties.DEFAULT_QSO_TOKEN_SECRET)
                .rejectDefaultQsoTokenSecretInProd());
        assertDoesNotThrow(() -> props(null, AppProperties.DEFAULT_QSO_TOKEN_SECRET)
                .rejectDefaultQsoTokenSecretInProd());
    }
}
