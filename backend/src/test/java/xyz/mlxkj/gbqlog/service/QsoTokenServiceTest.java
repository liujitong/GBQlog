package xyz.mlxkj.gbqlog.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 公开确认链接令牌的签名与校验。
 */
class QsoTokenServiceTest {

    private QsoTokenService service;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.setQsoTokenSecret("unit-test-secret-0123456789");
        service = new QsoTokenService(props);
    }

    @Test
    @DisplayName("生成的令牌可解析回原始 QSO id")
    void createAndParse() {
        String token = service.create(1234L);
        assertTrue(token.length() > 10);
        assertEquals(1234L, service.parse(token));
    }

    @Test
    @DisplayName("同一 QSO 的令牌都指回该 QSO，不同 QSO 的令牌不同")
    void tokenStability() {
        // 1.9.2 起令牌带签发时间（v2），同一秒内字面相同、跨秒就变，
        // 所以断言的是"都解析回同一个 QSO"，而不是字节完全相等
        assertEquals(42L, service.parse(service.create(42L)));
        assertEquals(42L, service.parse(service.create(42L)));
        assertNotEquals(service.create(42L), service.create(43L));
    }

    @Test
    @DisplayName("被篡改的令牌解析失败")
    void tamperedToken() {
        String token = service.create(88L);
        String tampered = token.substring(0, token.length() - 4) + "AAA";
        assertThrows(BizException.class, () -> service.parse(tampered));
    }

    @Test
    @DisplayName("不同密钥签发的令牌不能互认")
    void differentSecret() {
        String token = service.create(7L);
        AppProperties other = new AppProperties();
        other.setQsoTokenSecret("another-secret-9876543210");
        QsoTokenService otherService = new QsoTokenService(other);
        assertThrows(BizException.class, () -> otherService.parse(token));
    }

    @Test
    @DisplayName("非法输入视为无效链接")
    void invalidInput() {
        assertThrows(BizException.class, () -> service.parse("not-a-token"));
        assertThrows(BizException.class, () -> service.parse(""));
    }
}
