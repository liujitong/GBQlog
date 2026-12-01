package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import xyz.mlxkj.gbqlog.service.DxccService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-8：残缺的 {@code dxcc_prefix} 表要能自愈（AC-12）。
 *
 * <p>旧实现只在表为空时才导入内置 cty.txt，于是被截断成几千条的表永远补不回来：
 * 长前缀缺失会退化匹配到更短前缀，把呼号判到错误实体。现在改为"缺则补、多则不删"。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogdxcc;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class DxccSelfHealTest {

    @Autowired
    private DxccService dxccService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("内置 cty.txt 全量入库，抽三个前缀命中正确实体，重复执行结果一致")
    void bundledPrefixesLoadedAndStable() {
        dxccService.reload();
        int first = count();

        assertTrue(first >= 23_000, "cty.txt 全量应 ≥ 23000 条，实际 " + first);

        assertResolved("VP2E", "Anguilla", 12);
        assertResolved("KH8", "American Samoa", 9);
        assertResolved("3D2", "Fiji", 176);

        // 幂等：再跑一次条数不变、结果不变
        dxccService.reload();
        assertEquals(first, count(), "重复 reload 不应改变前缀条数");
        assertResolved("VP2E", "Anguilla", 12);
    }

    @Test
    @DisplayName("表被截断后 reload 能补齐缺失前缀")
    void reloadHealsTruncatedTable() {
        dxccService.reload();
        int full = count();
        assertTrue(full >= 23_000);

        // 模拟历史事故：长前缀被截掉（VP2E 就在其中）
        jdbc.update("DELETE FROM dxcc_prefix WHERE id IN ("
                + "SELECT id FROM dxcc_prefix WHERE prefix IN ('VP2E','KH8','3D2') "
                + "OR prefix LIKE 'VP2%' OR prefix LIKE 'KH8%' OR prefix LIKE '3D2%')");
        assertTrue(count() < full, "应当真的删掉了一些前缀");

        dxccService.reload();
        assertEquals(full, count(), "reload 后应补齐到原条数（缺则补、多则不删）");
        assertResolved("VP2E", "Anguilla", 12);
        assertResolved("KH8", "American Samoa", 9);
        assertResolved("3D2", "Fiji", 176);
    }

    private void assertResolved(String callsign, String entity, int code) {
        DxccService.DxccInfo info = dxccService.resolve(callsign);
        assertEquals(entity, info.entity(), callsign + " 的 DXCC 实体不对：" + info);
        assertEquals(code, info.code(), callsign + " 的 DXCC 编号不对：" + info);
    }

    private int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM dxcc_prefix", Integer.class);
        return n == null ? 0 : n;
    }
}
