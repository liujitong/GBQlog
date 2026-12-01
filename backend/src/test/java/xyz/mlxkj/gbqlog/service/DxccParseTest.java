package xyz.mlxkj.gbqlog.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.domain.entity.DxccPrefix;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * cty.dat 解析与实体归一。
 *
 * <p>锁死三条规则：</p>
 * <ol>
 *   <li>国内魔改 cty 文件里的「省 + China」伪实体必须归一到 {@code China}；
 *       否则 DXCC 计数会被拆成几十个"实体"。</li>
 *   <li>港澳台是独立实体（编号 386 / 321 / 152），但名字统一成「中国xx」。</li>
 *   <li>cty.dat 的经度是「西经为正」，解析后必须取负，否则地图东西半球镜像。</li>
 * </ol>
 */
class DxccParseTest {

    /** parse() 不碰数据库，mapper 传 null 即可。 */
    private final DxccService service = new DxccService(null, new xyz.mlxkj.gbqlog.util.DxccNames());

    @Test
    @DisplayName("实体归一：省 + China → China，港澳台 → 中国xx")
    void canonicalEntity() {
        assertEquals("China", DxccService.canonicalEntity("JiangXi China"));
        assertEquals("China", DxccService.canonicalEntity("BeiJing China"));
        assertEquals("China", DxccService.canonicalEntity("SuZhou JiangSu China"));
        assertEquals("China", DxccService.canonicalEntity("XinJiang China"));
        assertEquals("China", DxccService.canonicalEntity("China"));

        assertEquals("中国台湾", DxccService.canonicalEntity("Taiwan"));
        assertEquals("中国台湾", DxccService.canonicalEntity("Taiwan China"));
        assertEquals("中国香港", DxccService.canonicalEntity("Hong Kong China"));
        assertEquals("中国澳门", DxccService.canonicalEntity("Macao"));

        // 南海三个是真正的独立 DXCC 实体，不能被 "China" 后缀误伤；
        // 显示名统一用中文正名（黄岩岛不写作「斯卡伯勒礁」）
        assertEquals("南沙群岛", DxccService.canonicalEntity("Spratly Islands China"));
        assertEquals("黄岩岛", DxccService.canonicalEntity("Scarborough Reef China"));
        assertEquals("黄岩岛", DxccService.canonicalEntity("Scarborough Shoal"));
        assertEquals("东沙群岛", DxccService.canonicalEntity("Pratas Island"));
        assertEquals("黄岩岛", DxccService.canonicalEntity("黄岩岛"));
    }

    @Test
    @DisplayName("编号：China=318，台湾 386 / 香港 321 / 澳门 152，南海三实体各归各号")
    void codes() {
        assertEquals(318, service.codeOf("China"));
        assertEquals(386, service.codeOf("中国台湾"));
        assertEquals(321, service.codeOf("中国香港"));
        assertEquals(152, service.codeOf("中国澳门"));
        // 中文正名与 cty.dat 英文名都要能查到编号
        assertEquals(247, service.codeOf("南沙群岛"));
        assertEquals(247, service.codeOf("Spratly Is"));
        assertEquals(506, service.codeOf("黄岩岛"));
        assertEquals(506, service.codeOf("Scarborough Reef"));
        assertEquals(505, service.codeOf("东沙群岛"));
        assertEquals(505, service.codeOf("Pratas I"));
    }

    @Test
    @DisplayName("解析官方头行：经度取负、CQ/ITU 区、别名与 = 精确匹配")
    void parseSample() throws Exception {
        String sample = """
                Japan:   25:  45:  AS:   36.40:  -138.38:    -9.0:  JA:
                    7J,7K,JA,JE,=7N2DAB/LH,JR;
                JiangXi China:   24:  44:  AS:   28.68:  -115.89:    -8.0:  BY:
                    BG5,=BG5IOW;
                """;
        List<DxccPrefix> rows = service.parse(stream(sample));
        Map<String, DxccPrefix> byPrefix = rows.stream()
                .collect(Collectors.toMap(DxccPrefix::getPrefix, Function.identity(), (a, b) -> a));

        DxccPrefix japan = byPrefix.get("JA");
        assertNotNull(japan, "JA 应被解析出来：" + byPrefix.keySet());
        assertEquals("Japan", japan.getEntityName());
        assertEquals(25, japan.getCqZone());
        assertEquals(45, japan.getItuZone());
        assertEquals(0, new BigDecimal("-138.38").negate()
                .compareTo(japan.getLongitude()), "西经为正 → 解析后应是 +138.38（东经）");

        // 省 + China 归一后实体仍是 China，且拿到 318
        assertEquals("China", byPrefix.get("BG5").getEntityName());
        assertEquals(318, byPrefix.get("BG5").getDxccCode());

        // = 前缀走精确匹配，且前缀本身不带 =
        assertTrue(byPrefix.containsKey("BG5IOW"), "精确呼号应被收录：" + byPrefix.keySet());
        assertTrue(Boolean.TRUE.equals(byPrefix.get("BG5IOW").getExactMatch()));
        assertEquals("BG5IOW", byPrefix.get("BG5IOW").getPrefix());
    }

    @Test
    @DisplayName("主前缀带星号或小写后缀的实体不能被漏掉")
    void parsesSpecialMainPrefixes() throws Exception {
        // 官方 cty.dat 里这些写法很常见：
        //   *4U1V  —— 星号表示"含子前缀"，不是前缀的一部分
        //   3D2/c、3Y/b、JD/o —— 小写表示"该呼号带 /c、/b、/o 后缀才算这个实体"
        // 只认大写会让整行漏掉，而且它的别名行会被挂到上一个实体名下
        String sample = """
                Fiji:   32:  56:  OC:  -18.00:  -178.00:   -12.0:  3D2:
                    3D2,3DN;
                Conway Reef:   32:  56:  OC:  -22.00:  -175.00:   -12.0:  3D2/c:
                    =3D2CCC;
                Bouvet:   38:  67:  AF:  -54.42:    -3.38:    -1.0:  3Y/b:
                    =3Y/LB5SH;
                Vienna Intl Ctr:   15:  28:  EU:   48.20:   -16.30:   -1.0:  *4U1V:
                    =4U0IARU,=4U1VIC;
                """;
        Map<String, DxccPrefix> byPrefix = service.parse(stream(sample)).stream()
                .collect(Collectors.toMap(DxccPrefix::getPrefix, Function.identity(), (a, b) -> a));

        assertEquals("Conway Reef", byPrefix.get("3D2/C").getEntityName(),
                "小写后缀实体的主前缀应以 3D2/C 收录：" + byPrefix.keySet());
        assertEquals("Bouvet", byPrefix.get("3Y/B").getEntityName());
        assertEquals("Vienna Intl Ctr", byPrefix.get("4U1V").getEntityName(),
                "星号必须被剥掉");
        // 别名不能跑到上一个实体名下
        assertEquals("Conway Reef", byPrefix.get("3D2CCC").getEntityName());
        assertEquals("Vienna Intl Ctr", byPrefix.get("4U1VIC").getEntityName());
        assertEquals("Fiji", byPrefix.get("3D2").getEntityName(), "Fiji 自己的前缀不能被抢走");
    }

    @Test
    @DisplayName("内置 cty.txt：382 个实体、省份伪实体全部归一、日本落在东经")
    void parseBundled() throws Exception {
        List<DxccPrefix> rows;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("cty.txt")) {
            assertNotNull(in, "内置 cty.txt 必须随包发布");
            rows = service.parse(in);
        }
        assertTrue(rows.size() > 3000, "内置前缀条数异常：" + rows.size());

        long entities = rows.stream().map(DxccPrefix::getEntityName).distinct().count();
        assertTrue(entities > 300 && entities < 400, "实体数应在 DXCC 量级：" + entities);

        // 不能有任何"省 + China"残留
        List<String> leftovers = rows.stream()
                .map(DxccPrefix::getEntityName)
                .filter(n -> n.endsWith(" China") && !n.equals("China"))
                .distinct().toList();
        assertTrue(leftovers.isEmpty(), "仍存在省实体：" + leftovers);

        // 中国大陆的呼号统一落 China（国内文件按省拆成 BG2G / BG5I 这类四字符前缀，
        // 但实体名必须归一到 China，否则 DXCC 会被拆成几十个）
        Map<String, DxccPrefix> byPrefix = rows.stream()
                .collect(Collectors.toMap(DxccPrefix::getPrefix, Function.identity(), (a, b) -> a));
        assertEquals("China", byPrefix.get("BG2G").getEntityName());
        assertEquals(318, byPrefix.get("BG2G").getDxccCode());
        assertEquals("中国台湾", byPrefix.get("BV").getEntityName());
        assertEquals("中国香港", byPrefix.get("VR").getEntityName());
        assertEquals("中国澳门", byPrefix.get("XX9").getEntityName());

        // 日本经度必须是正的（东经），这是当年镜像 bug 的回归点
        assertTrue(byPrefix.get("JA").getLongitude().doubleValue() > 0,
                "日本应是东经：" + byPrefix.get("JA").getLongitude());

        // 前缀在库里唯一：解析结果不能出现重复前缀，否则批量插入会撞唯一索引
        assertEquals(rows.size(), byPrefix.size(), "解析结果存在重复前缀");
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
