package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 中国呼号 → 省级行政区。
 *
 * <p>这些断言锁死三件事：省份判定不能因为呼号写法（{@code BA2AA} / {@code BG2ABC} /
 * {@code B1AA}）而漂移；{@code /数字} 后缀要按<b>操作地</b>判（R4）；港澳台必须被认作中国领土。</p>
 *
 * <p>新增省份规则时先看工信部令第 22 号表 2，别凭印象改区间。</p>
 */
class ChinaProvincesTest {

    /** 31 个省级行政区（22 省 + 5 自治区 + 4 直辖市）逐条对照，值必须与 AC-1 表一致。 */
    private static final String[][] ALL_PROVINCES = {
            {"BG1ABC", "北京市", "Beijing"},
            {"BG2ABC", "黑龙江省", "Heilongjiang"},
            {"BG2IJK", "吉林省", "Jilin"},
            {"BG2QRS", "辽宁省", "Liaoning"},
            {"BG3ABC", "天津市", "Tianjin"},
            {"BG3GHI", "内蒙古自治区", "Inner Mongolia"},
            {"BG3MNO", "河北省", "Hebei"},
            {"BG3STU", "山西省", "Shanxi"},
            {"BG4ABC", "上海市", "Shanghai"},
            {"BG4IJK", "山东省", "Shandong"},
            {"BG4QRS", "江苏省", "Jiangsu"},
            {"BG5ABC", "浙江省", "Zhejiang"},
            {"BG5IOW", "江西省", "Jiangxi"},
            {"BG5QRS", "福建省", "Fujian"},
            {"BG6ABC", "安徽省", "Anhui"},
            {"BG6IJK", "河南省", "Henan"},
            {"BG6QRS", "湖北省", "Hubei"},
            {"BG7ABC", "湖南省", "Hunan"},
            {"BG7IJK", "广东省", "Guangdong"},
            {"BG7QRS", "广西壮族自治区", "Guangxi"},
            {"BG7YZ", "海南省", "Hainan"},
            {"BG8ABC", "四川省", "Sichuan"},
            {"BG8GHI", "重庆市", "Chongqing"},
            {"BG8MNO", "贵州省", "Guizhou"},
            {"BG8STU", "云南省", "Yunnan"},
            {"BG9ABC", "陕西省", "Shaanxi"},
            {"BG9GHI", "甘肃省", "Gansu"},
            {"BG9MNO", "宁夏回族自治区", "Ningxia"},
            {"BG9STU", "青海省", "Qinghai"},
            {"BG0ABC", "新疆维吾尔自治区", "Xinjiang"},
            {"BG0GHI", "西藏自治区", "Tibet"}
    };

    @Test
    @DisplayName("31 个省级行政区逐条判对，中英文都齐")
    void allThirtyOneProvinces() {
        assertEquals(31, ALL_PROVINCES.length, "省级行政区一共 31 个，少一个就是规则表缺项");
        for (String[] row : ALL_PROVINCES) {
            String call = row[0];
            assertEquals(row[1], ChinaProvinces.of(call), call + " 的省份");
            assertEquals(row[1], ChinaProvinces.ofTerritory(call), call + " 的地区（subdivision 口径）");
            assertEquals(row[2], ChinaProvinces.enOf(row[1]), row[1] + " 的英文名");
        }
    }

    @Test
    @DisplayName("分区号 + 后缀首字母定位到省")
    void byDistrictAndSuffix() {
        assertEquals("黑龙江省", ChinaProvinces.of("BG2ABC"), "分区 2、后缀 G ∈ [A,H]");
        assertEquals("吉林省", ChinaProvinces.of("BG2JXX"), "分区 2、后缀 J ∈ [I,P]");
        assertEquals("辽宁省", ChinaProvinces.of("BG2QXX"), "分区 2、后缀 Q ∈ [Q,X]");
        assertEquals("北京市", ChinaProvinces.of("BY1AA"), "分区 1 全区都是北京");
        assertEquals("江西省", ChinaProvinces.of("BG5IOW"), "分区 5、后缀 I ∈ [I,P] 是江西");
        assertEquals("福建省", ChinaProvinces.of("BG5QXX"), "分区 5、后缀 Q ∈ [Q,X] 是福建");
        assertEquals("浙江省", ChinaProvinces.of("BG5AXX"));
        assertEquals("江苏省", ChinaProvinces.of("BD4QXX"));
        assertEquals("广东省", ChinaProvinces.of("BG7JXX"));
        assertEquals("四川省", ChinaProvinces.of("BG8AXX"));
        assertEquals("新疆维吾尔自治区", ChinaProvinces.of("BG0AXX"));
    }

    @Test
    @DisplayName("跨区操作只到「区」这一级，回落不到具体省")
    void portableSuffix() {
        // 呼号本体是 2 区黑龙江；/5 只说明「在 5 区发射」，5 区含浙江/江西/福建，
        // 不能因为本体后缀字母是 G 就硬指浙江 —— 地区给「5 区」，state 仍是执照所在省。
        assertEquals("黑龙江省", ChinaProvinces.of("BG2ABC/5"), "ADIF STATE 仍写执照省份");
        assertEquals("5 区", ChinaProvinces.ofTerritory("BG2ABC/5"));
        assertEquals("5 区", ChinaProvinces.ofTerritory("bg2abc/5"), "大小写不敏感");
        assertEquals("Zone 5", ChinaProvinces.enOf(ChinaProvinces.ofTerritory("BG2ABC/5")));

        // 前缀式写法同理：B4/BG2ABC 表示在 4 区操作
        assertEquals("黑龙江省", ChinaProvinces.of("B4/BG2ABC"));
        assertEquals("4 区", ChinaProvinces.ofTerritory("B4/BG2ABC"));

        // 7 区的 I 段是广东，/2 表示在 2 区操作 → 只到区
        assertEquals("广东省", ChinaProvinces.of("BG7IJK/2"));
        assertEquals("2 区", ChinaProvinces.ofTerritory("BG7IJK/2"));

        // 操作区与执照区相同 → 省份仍可判定
        assertEquals("黑龙江省", ChinaProvinces.ofTerritory("BG2ABC/2"), "同区不降级");

        // 非纯数字后缀一律忽略
        assertEquals("江西省", ChinaProvinces.of("BG5IOW/P"));
        assertEquals("江西省", ChinaProvinces.ofTerritory("BG5IOW/P"));
        assertEquals("北京市", ChinaProvinces.of("BG1ABC/QRP"));
        assertEquals("黑龙江省", ChinaProvinces.of("BG2ABC/P"));

        // 多段后缀取最后一个纯数字段
        assertEquals("5 区", ChinaProvinces.ofTerritory("BG2ABC/5/QRP"));
    }

    @Test
    @DisplayName("呼号写法差异不影响省份判定")
    void callSignVariants() {
        // B1AA：省份码只有一位后缀，也必须能判出北京
        assertEquals("北京市", ChinaProvinces.of("B1AA"));
        assertEquals("黑龙江省", ChinaProvinces.of("bg2abc"));
        // 三位短呼号（特殊台）无法解析时不抛异常
        assertNull(ChinaProvinces.of("BY"));
        assertNull(ChinaProvinces.of(null));
    }

    @Test
    @DisplayName("港澳台：state 走实体名，subdivision 留空")
    void specialRegions() {
        // of() 供 state 双写，保持历史行为（实体名）
        assertEquals("中国香港", ChinaProvinces.of("VR2ABC"));
        assertEquals("中国澳门", ChinaProvinces.of("XX9ABC"));
        assertEquals("中国台湾", ChinaProvinces.of("BV2ABC"));
        assertEquals("中国台湾", ChinaProvinces.of("BX2ABC"));
        // ofTerritory() 供 subdivision 用：实体本身就是地区，不能再填一遍
        assertNull(ChinaProvinces.ofTerritory("VR2ABC"), "否则列表会出现「中国香港 · 中国香港」");
        assertNull(ChinaProvinces.ofTerritory("XX9ABC"));
        assertNull(ChinaProvinces.ofTerritory("BV2ABC"));
        // 英文名仍然可查（导出/英文界面用）
        assertEquals("Hong Kong", ChinaProvinces.enOf("中国香港"));
        assertEquals("Macao", ChinaProvinces.enOf("中国澳门"));
        assertEquals("Taiwan", ChinaProvinces.enOf("中国台湾"));

        assertTrue(ChinaProvinces.isChinaFamily("中国台湾"));
        assertTrue(ChinaProvinces.isChinaFamily("中国香港"));
        assertTrue(ChinaProvinces.isChinaFamily("中国澳门"));
        assertTrue(ChinaProvinces.isChinaFamily("Taiwan"), "未归一的历史数据也要认作中国");
        assertTrue(ChinaProvinces.isChinaFamily("Hong Kong"));
        assertTrue(ChinaProvinces.isChinaFamily("Macao"));
        assertTrue(ChinaProvinces.isChinaFamily("China"));
        // 南海诸岛实体也是中国领土，但不是"省"，不应被判成某个省
        assertNull(ChinaProvinces.of("1S0A"));
    }

    @Test
    @DisplayName("非中国呼号返回 null，不误伤邻近前缀")
    void foreignCallsigns() {
        assertNull(ChinaProvinces.of("JA1ABC"));
        assertNull(ChinaProvinces.of("K1ABC"));
        assertNull(ChinaProvinces.of("VK2ABC"));
        assertNull(ChinaProvinces.of("UA0ABC"));
        assertNull(ChinaProvinces.of(null));
        assertNull(ChinaProvinces.of(""));
        assertNull(ChinaProvinces.enOf("不存在的省"));
    }
}
