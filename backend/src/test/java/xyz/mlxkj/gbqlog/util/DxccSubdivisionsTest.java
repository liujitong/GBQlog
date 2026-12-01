package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 日本呼号 → 呼号区（DXCC 339 的下一级地区）。
 *
 * <p>规则文件是 {@code dxcc/subdivisions.tsv}，断言锁死三件最容易错的事：
 * 0 区是信越、9 区是北陆（不许互换）；7K~7N 恒属关东；区号取<b>第 3 位字符</b>
 * 而不是呼号里第一个数字（否则 8J1ABC 会变成北海道）。</p>
 */
class DxccSubdivisionsTest {

    private static final int JAPAN = 339;

    /** 10 个呼号区逐条对照（值不带区号，与 TX-5DR 命名一致）。 */
    private static final String[][] TEN_ZONES = {
            {"JA1ABC", "关东", "Kanto"},
            {"JA2ABC", "东海", "Tokai"},
            {"JA3ABC", "关西", "Kansai"},
            {"JA4ABC", "中国地方", "Chugoku"},
            {"JA5ABC", "四国", "Shikoku"},
            {"JA6ABC", "九州/冲绳", "Kyushu/Okinawa"},
            {"JA7ABC", "东北", "Tohoku"},
            {"JA8ABC", "北海道", "Hokkaido"},
            {"JA9ABC", "北陆", "Hokuriku"},
            {"JA0ABC", "信越", "Shinetsu"}
    };

    @Test
    @DisplayName("1~9、0 十个呼号区全覆盖，0 信越 / 9 北陆 不许记反")
    void tenZones() {
        for (String[] row : TEN_ZONES) {
            DxccSubdivisions.Region r = DxccSubdivisions.resolve(JAPAN, row[0]);
            assertNotNull(r, row[0] + " 应能判出地区");
            assertEquals(row[1], r.zh(), row[0] + " 的中文地区");
            assertEquals(row[2], r.en(), row[0] + " 的英文地区");
        }
        assertEquals("北陆", DxccSubdivisions.resolve(JAPAN, "JA9ABC").zh(), "9 区是北陆（富山/石川/福井）");
        assertEquals("信越", DxccSubdivisions.resolve(JAPAN, "JA0ABC").zh(), "0 区是信越（长野/新潟）");
    }

    @Test
    @DisplayName("7K~7N 例外：不论数字恒属关东")
    void kantoException() {
        for (String call : new String[]{"7K4AA", "7L1AA", "7M2AA", "7N3AA"}) {
            DxccSubdivisions.Region r = DxccSubdivisions.resolve(JAPAN, call);
            assertNotNull(r, call + " 应命中 7K-7N 例外");
            assertEquals("关东", r.zh(), call + " 恒属关东，不得按第 3 位数字判");
        }
        // 7J 不在 7K~7N 里，走常规第 3 位数字
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "7J1ABC").zh());
        assertEquals("关西", DxccSubdivisions.resolve(JAPAN, "7J3ABC").zh());
    }

    @Test
    @DisplayName("特殊台取第 3 位字符，不取呼号里第一个数字")
    void thirdCharacter() {
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "8J1ABC").zh(), "8J1 是 1 区，不是 8 区");
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "8N1ABC").zh(), "8N1 同样是 1 区");
        assertEquals("北海道", DxccSubdivisions.resolve(JAPAN, "8J8ABC").zh(), "第 3 位是 8 才是北海道");
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "je1abc").zh(), "大小写不敏感");
    }

    @Test
    @DisplayName("/数字 覆盖区号，非数字后缀忽略，JD1 判空")
    void suffixAndOgasawara() {
        assertEquals("关西", DxccSubdivisions.resolve(JAPAN, "JA1ABC/3").zh(), "/3 表示在 3 区操作");
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "JA1ABC/P").zh(), "/P 不改变区号");
        assertEquals("关东", DxccSubdivisions.resolve(JAPAN, "JA1ABC/QRP").zh());
        // 小笠原/南鸟岛是独立 DXCC 实体，不按日本本土判
        assertNull(DxccSubdivisions.resolve(JAPAN, "JD1ABC"), "JD1 必须判空");
        // 第 3 位不是数字 / 没有该实体的规则
        assertNull(DxccSubdivisions.resolve(JAPAN, "W1AW"));
        assertNull(DxccSubdivisions.resolve(318, "JA1ABC"), "中国没有 TSV 规则，走 ChinaProvinces");
        assertNull(DxccSubdivisions.resolve(null, "JA1ABC"));
        assertNull(DxccSubdivisions.resolve(JAPAN, null));
        assertNull(DxccSubdivisions.resolve(JAPAN, "JA"));
    }

    @Test
    @DisplayName("规则文件确实被加载（不是空表降级）")
    void rulesLoaded() {
        assertEquals(1, DxccSubdivisions.size(), "本版只有 Japan(339) 一个实体有规则");
    }
}
