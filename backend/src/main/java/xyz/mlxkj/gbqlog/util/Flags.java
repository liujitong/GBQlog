package xyz.mlxkj.gbqlog.util;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DXCC 实体 → 国旗 emoji。
 *
 * <p>不依赖任何外部图片接口：emoji 旗帜就是两个「区域指示符号」字符拼出来的
 * （U+1F1E6 起），由 ISO 3166-1 二字码换算即可，离线可用、不产生任何网络请求。
 * 只有「实体 → 二字码」这一层需要一张表。</p>
 *
 * <p><b>中国相关</b>：中国大陆、台湾地区、香港、澳门的 DXCC 实体在竞赛里是分开的
 * （China 318 / Taiwan 386 / Hong Kong 321 / Macao 152），名字统一用
 * 「中国台湾 / 中国香港 / 中国澳门」。旗帜分两种：</p>
 * <ul>
 *   <li>中国大陆、<b>中国台湾</b>、南海诸岛（南沙群岛 / 黄岩岛 / 东沙群岛）
 *       一律中华人民共和国国旗 🇨🇳，任何情况下都不出现台湾地区旗帜或殖民时期旗帜；</li>
 *   <li><b>中国香港</b>用 🇭🇰、<b>中国澳门</b>用 🇲🇴 —— 五星红旗与紫荆花旗 / 莲花旗
 *       同属一个中国下的区旗，标识清晰且不涉及主权表述。</li>
 * </ul>
 */
public final class Flags {

    /** 查不到时用的占位符，避免前端出现空白。 */
    public static final String UNKNOWN = "🌐";

    private static final Map<String, String> ISO2 = new LinkedHashMap<>();

    static {
        // ---- 中国及特别行政区 ----
        put("CN", "china", "中国", "中国台湾", "taiwan",
                // 南海诸岛按中国领土展示，用中文正名而不是外文译名：
                // 黄岩岛（cty.dat 写作 Scarborough Reef，菲律宾称 Bajo de Masinloc）、
                // 南沙群岛（Spratly Is）、东沙群岛（Pratas I）
                "黄岩岛", "scarborough reef",
                "南沙群岛", "spratly is",
                "东沙群岛", "pratas i");
        put("HK", "中国香港", "hong kong");
        put("MO", "中国澳门", "macao", "macau");
        // ---- 亚洲 ----
        put("JP", "japan", "日本");
        put("KR", "republic of korea", "south korea", "korea");
        put("KP", "democratic people's rep. of korea", "north korea");
        put("MN", "mongolia");
        put("IN", "india");
        put("PK", "pakistan");
        put("BD", "bangladesh");
        put("LK", "sri lanka");
        put("NP", "nepal");
        put("BT", "bhutan");
        put("MM", "myanmar");
        put("TH", "thailand");
        put("LA", "laos");
        put("KH", "cambodia");
        put("VN", "vietnam");
        put("MY", "west malaysia", "east malaysia", "malaysia");
        put("SG", "singapore");
        put("ID", "indonesia");
        put("PH", "philippines");
        put("BN", "brunei darussalam");
        put("TL", "timor-leste");
        put("MV", "maldives");
        put("AF", "afghanistan");
        put("IR", "iran");
        put("IQ", "iraq");
        put("SY", "syria");
        put("LB", "lebanon");
        put("JO", "jordan");
        put("IL", "israel");
        put("SA", "saudi arabia");
        put("AE", "united arab emirates");
        put("QA", "qatar");
        put("KW", "kuwait");
        put("BH", "bahrain");
        put("OM", "oman");
        put("YE", "yemen");
        put("TR", "turkey");
        put("CY", "cyprus", "northern cyprus");
        put("GE", "georgia");
        put("AM", "armenia");
        put("AZ", "azerbaijan");
        put("KZ", "kazakhstan");
        put("UZ", "uzbekistan");
        put("TM", "turkmenistan");
        put("TJ", "tajikistan");
        put("KG", "kyrgyzstan");
        // ---- 欧洲 ----
        put("RU", "european russia", "asiatic russia", "kaliningrad", "russia");
        put("UA", "ukraine");
        put("BY", "belarus");
        put("MD", "moldova");
        put("RO", "romania");
        put("BG", "bulgaria");
        put("GR", "greece", "crete", "dodecanese");
        put("AL", "albania");
        put("MK", "north macedonia");
        put("RS", "serbia");
        put("ME", "montenegro");
        put("BA", "bosnia-herzegovina");
        put("HR", "croatia");
        put("SI", "slovenia");
        put("HU", "hungary");
        put("AT", "austria");
        put("CZ", "czech republic");
        put("SK", "slovak republic");
        put("PL", "poland");
        put("DE", "germany", "fed. rep. of germany");
        put("CH", "switzerland");
        put("LI", "liechtenstein");
        put("IT", "italy", "sicily", "sardinia");
        put("MT", "malta");
        put("VA", "vatican");
        put("SM", "san marino");
        put("MC", "monaco");
        put("FR", "france", "corsica");
        put("BE", "belgium");
        put("NL", "netherlands");
        put("LU", "luxembourg");
        put("GB", "england", "scotland", "wales", "northern ireland",
                "isle of man", "jersey", "guernsey", "united kingdom");
        put("IE", "ireland");
        put("ES", "spain", "balearic is", "canary is", "ceuta & melilla");
        put("PT", "portugal", "madeira is", "azores");
        put("AD", "andorra");
        put("GI", "gibraltar");
        put("IS", "iceland");
        put("NO", "norway", "svalbard", "jan mayen");
        put("SE", "sweden");
        put("FI", "finland", "aland is");
        put("DK", "denmark");
        put("EE", "estonia");
        put("LV", "latvia");
        put("LT", "lithuania");
        // ---- 非洲 ----
        put("EG", "egypt");
        put("LY", "libya");
        put("TN", "tunisia");
        put("DZ", "algeria");
        put("MA", "morocco");
        put("SD", "sudan");
        put("ET", "ethiopia");
        put("KE", "kenya");
        put("TZ", "tanzania");
        put("UG", "uganda");
        put("NG", "nigeria");
        put("GH", "ghana");
        put("CI", "cote d'ivoire", "ivory coast");
        put("SN", "senegal");
        put("ML", "mali");
        put("BF", "burkina faso");
        put("NE", "niger");
        put("TD", "chad");
        put("CM", "cameroon");
        put("GA", "gabon");
        put("CG", "republic of the congo", "congo");
        put("CD", "democratic republic of the congo");
        put("AO", "angola");
        put("ZM", "zambia");
        put("ZW", "zimbabwe");
        put("MZ", "mozambique");
        put("ZA", "republic of south africa", "south africa");
        put("NA", "namibia");
        put("BW", "botswana");
        put("ZW", "zimbabwe");
        put("MW", "malawi");
        put("MG", "madagascar");
        put("MU", "mauritius");
        put("RE", "reunion i");
        put("SC", "seychelles");
        put("KM", "comoros");
        put("DJ", "djibouti");
        put("SO", "somalia");
        put("ER", "eritrea");
        put("RW", "rwanda");
        put("BI", "burundi");
        put("LS", "lesotho");
        put("SZ", "kingdom of eswatini", "swaziland");
        put("GM", "the gambia", "gambia");
        put("GN", "guinea");
        put("GW", "guinea-bissau");
        put("SL", "sierra leone");
        put("LR", "liberia");
        put("TG", "togo");
        put("BJ", "benin");
        put("MR", "mauritania");
        put("CV", "cape verde");
        put("ST", "sao tome & principe");
        // ---- 美洲 ----
        put("US", "united states", "alaska", "hawaii");
        put("CA", "canada");
        put("MX", "mexico", "revillagigedo");
        put("GT", "guatemala");
        put("BZ", "belize");
        put("HN", "honduras");
        put("SV", "el salvador");
        put("NI", "nicaragua");
        put("CR", "costa rica");
        put("PA", "panama");
        put("CU", "cuba", "guantanamo bay");
        put("JM", "jamaica");
        put("HT", "haiti");
        put("DO", "dominican republic");
        put("PR", "puerto rico", "desecheo i");
        put("VI", "virgin is");
        put("VG", "british virgin is");
        put("AI", "anguilla");
        put("AG", "antigua & barbuda");
        put("DM", "dominica");
        put("GD", "grenada");
        put("MS", "montserrat");
        put("KN", "st kitts & nevis");
        put("LC", "st lucia");
        put("VC", "st vincent");
        put("BB", "barbados");
        put("TT", "trinidad & tobago");
        put("BS", "bahamas");
        put("BM", "bermuda");
        put("KY", "cayman is");
        put("TC", "turks & caicos is");
        put("GL", "greenland");
        put("CO", "colombia");
        put("VE", "venezuela");
        put("GY", "guyana");
        put("SR", "suriname");
        put("GF", "french guiana");
        put("BR", "brazil", "fernando de noronha");
        put("EC", "ecuador", "galapagos is");
        put("PE", "peru");
        put("BO", "bolivia");
        put("PY", "paraguay");
        put("UY", "uruguay");
        put("AR", "argentina");
        put("CL", "chile", "easter i", "juan fernandez is");
        put("FK", "falkland is");
        // ---- 大洋洲 ----
        put("AU", "australia", "lord howe i", "macquarie i", "cocos (keeling) is", "christmas i");
        put("NZ", "new zealand", "chatham is", "kermadec is", "auckland is",
                "campbell i", "antipodes i", "snares i", "bounty is");
        put("PG", "papua new guinea");
        put("NC", "new caledonia");
        put("VU", "vanuatu");
        put("SB", "solomon is");
        put("FJ", "fiji");
        put("TO", "tonga");
        put("WS", "samoa");
        put("AS", "american samoa", "swains i");
        put("GU", "guam");
        put("MP", "mariana is");
        put("PW", "palau");
        put("FM", "micronesia");
        put("MH", "marshall is");
        put("KI", "c. kiribati (british phoenix is)", "e. kiribati (line is)", "kiribati");
        put("NR", "nauru");
        put("TV", "tuvalu");
        put("TK", "tokelau is");
        put("NU", "niue");
        put("CK", "north cook is", "south cook is", "cook is");
        put("WF", "wallis & futuna");
        put("PF", "french polynesia");
        put("NF", "norfolk i");
        put("UM", "wake i", "midway i", "johnston i", "palmyra i", "jarvis i",
                "baker & howland is", "navassa i");
        // ---- 其他 ----
        put("AQ", "antarctica", "peter 1 island", "south shetland islands", "south orkney islands");

        // ---- 海外领地 / 属地 ----
        // cty.dat 把这些地方单独列成实体（DXCC 也算独立实体），但它们没有自己的
        // emoji 旗帜，因此按其主权国展示 —— 与"台湾显示五星红旗"是同一套原则。
        put("AQ", "south shetland is", "south orkney is", "peter 1 i");
        put("AU", "macquarie i", "lord howe i", "mellish reef", "willis i");
        put("BR", "fernando de noronha", "st peter & st paul", "trindade & martim vaz");
        put("CL", "easter i", "juan fernandez is", "san felix & san ambrosio");
        put("CO", "san andres & providencia", "malpelo i");
        put("FJ", "conway reef", "rotuma i");
        put("FI", "market reef", "aland is");
        put("FR", "clipperton i");
        put("GB", "shetland is");
        put("GR", "mount athos", "crete", "dodecanese");
        put("IN", "andaman & nicobar is", "lakshadweep is");
        put("JP", "minami torishima", "ogasawara");
        put("KI", "western kiribati", "central kiribati", "eastern kiribati",
                "banaba i", "christmas i");
        put("MU", "agalega & st brandon", "rodriguez i");
        put("NC", "chesterfield is");
        put("NZ", "n z subantarctic is");
        put("PF", "austral is", "marquesas is");
        put("PN", "pitcairn i", "ducie i");
        put("RU", "franz josef land");
        put("SB", "temotu province", "solomon is");
        put("SH", "st helena", "ascension i", "tristan da cunha & gough");
        put("TF", "amsterdam & st paul is", "crozet i", "kerguelen is",
                "st paul i", "glorioso is", "juan de nova, europa", "tromelin i");
        put("TR", "asiatic turkey", "european turkey");
        put("UM", "johnston i", "midway i", "palmyra & jarvis is", "kure i",
                "wake i", "navassa i");
        put("VE", "aves i");
        put("ZA", "pr edward & marion is");

        // ---- 有自己二字码的属地 ----
        put("AW", "aruba");
        put("BL", "st barthelemy");
        put("BQ", "bonaire", "saba & st eustatius");
        put("BV", "bouvet");
        put("CW", "curacao");
        put("FO", "faroe is");
        put("GP", "guadeloupe");
        put("GS", "south georgia i", "south sandwich is");
        put("HM", "heard i");
        put("IO", "chagos is");
        put("MF", "st martin");
        put("MQ", "martinique");
        put("PM", "st pierre & miquelon");
        put("PS", "palestine");
        put("RE", "reunion i");
        put("SJ", "bear i");
        put("SS", "south sudan");
        put("SX", "sint maarten");
        put("YT", "mayotte");

        // ---- 主权的"机构 / 特殊情况" ----
        // 万国邮联、联合国、维也纳国际中心在 cty.dat 里有独立前缀，旗帜取所在国
        put("CH", "itu hq");
        put("US", "united nations hq");
        put("AT", "vienna international center");
        put("MT", "sov mil order of malta");
        put("CD", "democratic republic of the congo");
        put("CG", "congo");
        put("CF", "central african republic");
        put("GQ", "equatorial guinea", "annobon i");
        put("GW", "guinea-bissau");
        put("TL", "timor - leste");
        put("EH", "western sahara");
        put("CY", "uk base areas on cyprus");
        put("IT", "african italy", "sicily", "sardinia");
        put("VA", "vatican city", "vatican");
        put("CA", "sable is");
        put("CV", "cabo verde", "cape verde");
        put("WF", "wallis & futuna is");
        put("VI", "us virgin is");
        put("PR", "desecheo is");
        put("CR", "cocos is");
        put("KP", "democratic people s republic of korea", "dpr of korea");
    }

    private static void put(String iso2, String... names) {
        for (String n : names) {
            ISO2.putIfAbsent(normalize(n), iso2);
        }
    }

    /**
     * 实体名归一。
     *
     * <p>cty.dat 的写法和本表的写法经常只差一点：{@code Falkland Islands} 与
     * {@code Falkland Is}、{@code Republic of Kosovo} 与 {@code Kosovo}、
     * {@code Cabo Verde} 与 {@code Cape Verde}。不归一就会有上百个实体显示成 🌐。
     * 这里把可机械折叠的差异都折掉：复数 islands/island → is、{@code St.} → {@code St}、
     * 前缀 {@code Republic of} / {@code Fed. Rep. of} / {@code Dem. Rep. of} 去掉。</p>
     */
    private static String normalize(String name) {
        String s = name.toLowerCase(Locale.ROOT)
                .replace('‐', '-')
                .replace('’', '\'')
                .replace('.', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        s = s.replaceAll("\\bislands\\b", "is").replaceAll("\\bisland\\b", "is");
        // 顺序有讲究：先展开 "Dem. Rep. of" 再统一去掉 "Republic of"，
        // 两边都走同一套替换才能收敛到同一个键（否则 put 侧与查询侧结果不一致）。
        s = s.replaceAll("\\bdem\\s+rep\\s+of (the )?", "democratic republic of ");
        s = s.replaceAll("\\bfed\\s+rep\\s+of ", "");
        s = s.replaceAll("\\brepublic of (the )?", "");
        s = s.replaceAll("\\bdpr of ", "democratic people s republic of ");
        s = s.replaceAll("\\bintl ctr\\b", "international center");
        // 末尾的 "I" / "I." 也是 "Island" 的缩写：Norfolk I / Pratas I → norfolk is
        s = s.replaceAll("\\s+i$", " is");
        return s.replaceAll("\\s+", " ").trim();
    }

    private Flags() {
    }

    /**
     * 按 DXCC 实体名取国旗 emoji。
     *
     * @param entity 实体名（如 {@code Japan}、{@code 中国台湾}）
     * @return 旗帜 emoji；无法识别时返回 {@link #UNKNOWN}
     */
    public static String ofEntity(String entity) {
        if (entity == null || entity.isBlank()) {
            return UNKNOWN;
        }
        // 港澳排在中国判定之前：它们的名字里也带「中国」，但要用自己的区旗
        String hkMo = hkMoIso(entity);
        if (hkMo != null) {
            return emoji(hkMo);
        }
        // 中国大陆与台湾地区一律五星红旗
        if (ChinaProvinces.isChinaFamily(entity) || entity.contains("中国")) {
            return emoji("CN");
        }
        String iso2 = ISO2.get(normalize(entity));
        if (iso2 == null) {
            return UNKNOWN;
        }
        return emoji(iso2);
    }

    /** 港澳二字码；不是港澳返回 null。 */
    private static String hkMoIso(String entity) {
        String key = normalize(entity);
        return switch (key) {
            case "中国香港", "hong kong", "hong kong china" -> "HK";
            case "中国澳门", "macao", "macau", "macao china" -> "MO";
            default -> null;
        };
    }

    /** ISO 3166-1 二字码 → 国旗 emoji。 */
    public static String emoji(String iso2) {
        if (iso2 == null || iso2.length() != 2) {
            return UNKNOWN;
        }
        int first = 0x1F1E6 + (Character.toUpperCase(iso2.charAt(0)) - 'A');
        int second = 0x1F1E6 + (Character.toUpperCase(iso2.charAt(1)) - 'A');
        return new String(Character.toChars(first)) + new String(Character.toChars(second));
    }

    /** 实体名 → ISO 二字码，查不到返回 null。 */
    public static String iso2Of(String entity) {
        if (entity == null) {
            return null;
        }
        String hkMo = hkMoIso(entity);
        if (hkMo != null) {
            return hkMo;
        }
        if (ChinaProvinces.isChinaFamily(entity) || entity.contains("中国")) {
            return "CN";
        }
        return ISO2.get(normalize(entity));
    }
}
