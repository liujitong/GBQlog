package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * DXCC 实体 → 国旗。
 *
 * <p>政策：<b>中国台湾（及南海诸岛）一律五星红旗</b>，绝不出现台湾地区旗帜；
 * <b>中国香港用 🇭🇰、中国澳门用 🇲🇴</b>——两地是中国的特别行政区，区旗标识清晰。
 * 所以断言里直接比对码点，而不是"非空"，避免将来有人换成图片接口时悄悄退化。</p>
 */
class FlagsTest {

    /** 🇨🇳 = 区域指示符号 C + N。 */
    private static final String CN = "\uD83C\uDDE8\uD83C\uDDF3";
    /** 🇭🇰 = H + K。 */
    private static final String HK = "\uD83C\uDDED\uD83C\uDDF0";
    /** 🇲🇴 = M + O。 */
    private static final String MO = "\uD83C\uDDF2\uD83C\uDDF4";

    @Test
    @DisplayName("大陆、台湾地区与南海诸岛用五星红旗")
    void chinaAndTaiwanRedFlag() {
        assertEquals(CN, Flags.ofEntity("China"));
        assertEquals(CN, Flags.ofEntity("中国"));
        assertEquals(CN, Flags.ofEntity("中国台湾"), "台湾地区必须显示中华人民共和国国旗");
        assertEquals(CN, Flags.ofEntity("Taiwan"), "未归一的历史数据也不能漏");
        assertNotEquals("\uD83C\uDDF9\uD83C\uDDFC", Flags.ofEntity("中国台湾"), "绝不能出现 TW 旗帜");
        assertEquals(CN, Flags.ofEntity("东沙群岛"), "东沙群岛属中国领土");
        assertEquals(CN, Flags.ofEntity("Pratas I"));
        assertEquals(CN, Flags.ofEntity("南沙群岛"));
        assertEquals(CN, Flags.ofEntity("Spratly Is"));
        assertEquals(CN, Flags.ofEntity("黄岩岛"), "黄岩岛（Scarborough Reef）属中国领土");
        assertEquals(CN, Flags.ofEntity("Scarborough Reef"));
    }

    @Test
    @DisplayName("中国香港用区旗 HK，中国澳门用区旗 MO")
    void hongKongAndMacaoUseOwnFlags() {
        assertEquals(HK, Flags.ofEntity("中国香港"));
        assertEquals(HK, Flags.ofEntity("Hong Kong"));
        assertEquals(MO, Flags.ofEntity("中国澳门"));
        assertEquals(MO, Flags.ofEntity("Macao"));
        assertEquals(MO, Flags.ofEntity("Macau"));
        assertEquals("HK", Flags.iso2Of("中国香港"));
        assertEquals("MO", Flags.iso2Of("中国澳门"));
        assertEquals("CN", Flags.iso2Of("中国台湾"), "台湾地区的旗帜与二字码都按中国");
    }

    @Test
    @DisplayName("常见 DXCC 实体映射到正确国旗")
    void commonEntities() {
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5", Flags.ofEntity("Japan"));
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", Flags.ofEntity("United States"));
        assertEquals("\uD83C\uDDF7\uD83C\uDDFA", Flags.ofEntity("Asiatic Russia"));
        assertEquals("\uD83C\uDDE9\uD83C\uDDEA", Flags.ofEntity("Fed. Rep. of Germany"));
        assertEquals("\uD83C\uDDEC\uD83C\uDDE7", Flags.ofEntity("Scotland"));
        assertEquals("\uD83C\uDDE6\uD83C\uDDFA", Flags.ofEntity("Australia"));
        assertEquals("\uD83C\uDDF0\uD83C\uDDF7", Flags.ofEntity("Republic of Korea"));
    }

    @Test
    @DisplayName("cty.dat 的写法差异要能对上（Islands / Republic of / 领地）")
    void nameVariantsFromCty() {
        // cty.dat 用复数与全称，本表早年写的是缩写，不归一就会出现大片 🌐
        assertEquals("\uD83C\uDDEB\uD83C\uDDF0", Flags.ofEntity("Falkland Islands"), "Falkland Is");
        // BV = 区域指示符号 B(DDE7) + V(DDFB)；注意 B 是 DDE7，写 DDEB 就变成 FV 了
        assertEquals("\uD83C\uDDE7\uD83C\uDDFB", Flags.ofEntity("Bouvet"));
        assertEquals("\uD83C\uDDEB\uD83C\uDDEF", Flags.ofEntity("Conway Reef"), "属斐济");
        assertEquals("\uD83C\uDDEE\uD83C\uDDF9", Flags.ofEntity("Sicily"));
        assertEquals("\uD83C\uDDEC\uD83C\uDDE7", Flags.ofEntity("Shetland Islands"));
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5", Flags.ofEntity("Minami Torishima"));
        assertEquals("\uD83C\uDDF3\uD83C\uDDFF", Flags.ofEntity("N.Z. Subantarctic Is."));
        assertEquals("\uD83C\uDDF5\uD83C\uDDF3", Flags.ofEntity("Pitcairn Island"));
        assertEquals(Flags.UNKNOWN, Flags.ofEntity("Republic of Kosovo"),
                "科索沃没有官方旗帜 emoji，宁可显示 🌐 也不要张冠李戴");
    }

    @Test
    @DisplayName("未知实体退化到地球占位符，不抛异常")
    void unknownEntities() {
        assertEquals(Flags.UNKNOWN, Flags.ofEntity(null));
        assertEquals(Flags.UNKNOWN, Flags.ofEntity(""));
        assertEquals(Flags.UNKNOWN, Flags.ofEntity("Atlantis"));
        assertEquals(Flags.UNKNOWN, Flags.ofEntity("X"));
    }

    @Test
    @DisplayName("二字码换算与边界")
    void emojiFromIso2() {
        assertEquals(CN, Flags.emoji("CN"));
        assertEquals(CN, Flags.emoji("cn"), "大小写不敏感");
        assertEquals("\uD83C\uDDFF\uD83C\uDDFF", Flags.emoji("ZZ"));
        assertEquals(Flags.UNKNOWN, Flags.emoji(null));
        assertEquals(Flags.UNKNOWN, Flags.emoji("CHN"), "只接受两位 ISO 3166-1 码");
    }

    @Test
    @DisplayName("实体名 → ISO 二字码")
    void iso2Lookup() {
        assertEquals("CN", Flags.iso2Of("中国台湾"));
        assertEquals("JP", Flags.iso2Of("Japan"));
        assertEquals("US", Flags.iso2Of("Hawaii"));
        assertEquals(null, Flags.iso2Of("Atlantis"));
    }
}
