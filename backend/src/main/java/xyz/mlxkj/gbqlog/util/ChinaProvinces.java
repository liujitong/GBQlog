package xyz.mlxkj.gbqlog.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 中国（含港澳台）呼号 → 省级行政区。
 *
 * <p>依据工业和信息化部《业余无线电台管理办法》（工信部令第 22 号）表 1 / 表 2：
 * 呼号第三位是分区号，第四位起的后缀首字母区间进一步指到省。例如
 * {@code N0CALL} → 分区 2、后缀首字母 G ∈ [AA,HZ] → 黑龙江省。</p>
 *
 * <p><b>带 {@code /数字} 后缀时按操作地判</b>：{@code N0CALL/5} 表示在 5 区操作，
 * 分区号取后缀里的数字，后缀首字母仍取本体呼号（{@code N0CALL} → G），
 * 因此判成浙江省而不是黑龙江省。{@code /P}、{@code /QRP}、{@code /LH}
 * 这类非纯数字后缀不改变判定。</p>
 *
 * <p>本类有两个出口，语义不同，不要混用：</p>
 * <ul>
 *   <li>{@link #of(String)} —— 给 {@code qso.state}（ADIF STATE）用，港澳台会返回
 *       「中国香港 / 中国澳门 / 中国台湾」这类实体名；</li>
 *   <li>{@link #ofTerritory(String)} —— 给 {@code qso.subdivision} 用，港澳台返回
 *       {@code null}（它们的 DXCC 实体本身就是地区，再填一遍会渲染成
 *       「中国香港 · 中国香港」）。</li>
 * </ul>
 *
 * <p><b>注意</b>：本类只负责"这条通联在哪个省"，<b>不改变 DXCC 实体</b>。
 * 按照 ARRL DXCC 规则，中国大陆全境都是 <b>China（318）</b> 一个实体，
 * 不会因为呼号来自江西就变成"JiangXi China"。</p>
 */
public final class ChinaProvinces {

    /** 分区号 + 后缀首字母区间 → 省级行政区。区间按官方表 2 的顺序书写，[from, to] 闭区间。 */
    private record Rule(int district, char from, char to, String province) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(1, 'A', 'X', "北京市"),
            new Rule(2, 'A', 'H', "黑龙江省"),
            new Rule(2, 'I', 'P', "吉林省"),
            new Rule(2, 'Q', 'X', "辽宁省"),
            new Rule(3, 'A', 'F', "天津市"),
            new Rule(3, 'G', 'L', "内蒙古自治区"),
            new Rule(3, 'M', 'R', "河北省"),
            new Rule(3, 'S', 'X', "山西省"),
            new Rule(4, 'A', 'H', "上海市"),
            new Rule(4, 'I', 'P', "山东省"),
            new Rule(4, 'Q', 'X', "江苏省"),
            new Rule(5, 'A', 'H', "浙江省"),
            new Rule(5, 'I', 'P', "江西省"),
            new Rule(5, 'Q', 'X', "福建省"),
            new Rule(6, 'A', 'H', "安徽省"),
            new Rule(6, 'I', 'P', "河南省"),
            new Rule(6, 'Q', 'X', "湖北省"),
            new Rule(7, 'A', 'H', "湖南省"),
            new Rule(7, 'I', 'P', "广东省"),
            new Rule(7, 'Q', 'X', "广西壮族自治区"),
            new Rule(7, 'Y', 'Z', "海南省"),
            new Rule(8, 'A', 'F', "四川省"),
            new Rule(8, 'G', 'L', "重庆市"),
            new Rule(8, 'M', 'R', "贵州省"),
            new Rule(8, 'S', 'X', "云南省"),
            new Rule(9, 'A', 'F', "陕西省"),
            new Rule(9, 'G', 'L', "甘肃省"),
            new Rule(9, 'M', 'R', "宁夏回族自治区"),
            new Rule(9, 'S', 'X', "青海省"),
            new Rule(0, 'A', 'F', "新疆维吾尔自治区"),
            new Rule(0, 'G', 'L', "西藏自治区")
    );

    /** 特别行政区与台湾地区：没有 1~9 分区号，按呼号前缀直接判定。 */
    private static final List<String[]> SPECIAL = List.of(
            new String[]{"VR", "中国香港"},
            new String[]{"XX", "中国澳门"},
            new String[]{"BV", "中国台湾"},
            new String[]{"BU", "中国台湾"},
            new String[]{"BW", "中国台湾"},
            new String[]{"BM", "中国台湾"},
            new String[]{"BN", "中国台湾"},
            new String[]{"BO", "中国台湾"},
            new String[]{"BP", "中国台湾"},
            new String[]{"BQ", "中国台湾"},
            new String[]{"BX", "中国台湾"}
    );

    /** 省级行政区全称 → 英文短名（与 TX-5DR 的 PROVINCE_EN_MAP 对齐）。 */
    private static final Map<String, String> EN = new LinkedHashMap<>();

    static {
        EN.put("北京市", "Beijing");
        EN.put("天津市", "Tianjin");
        EN.put("上海市", "Shanghai");
        EN.put("重庆市", "Chongqing");
        EN.put("河北省", "Hebei");
        EN.put("山西省", "Shanxi");
        EN.put("辽宁省", "Liaoning");
        EN.put("吉林省", "Jilin");
        EN.put("黑龙江省", "Heilongjiang");
        EN.put("江苏省", "Jiangsu");
        EN.put("浙江省", "Zhejiang");
        EN.put("安徽省", "Anhui");
        EN.put("福建省", "Fujian");
        EN.put("江西省", "Jiangxi");
        EN.put("山东省", "Shandong");
        EN.put("河南省", "Henan");
        EN.put("湖北省", "Hubei");
        EN.put("湖南省", "Hunan");
        EN.put("广东省", "Guangdong");
        EN.put("海南省", "Hainan");
        EN.put("四川省", "Sichuan");
        EN.put("贵州省", "Guizhou");
        EN.put("云南省", "Yunnan");
        EN.put("陕西省", "Shaanxi");
        EN.put("甘肃省", "Gansu");
        EN.put("青海省", "Qinghai");
        EN.put("内蒙古自治区", "Inner Mongolia");
        EN.put("广西壮族自治区", "Guangxi");
        EN.put("西藏自治区", "Tibet");
        EN.put("宁夏回族自治区", "Ningxia");
        EN.put("新疆维吾尔自治区", "Xinjiang");
        EN.put("中国香港", "Hong Kong");
        EN.put("中国澳门", "Macao");
        EN.put("中国台湾", "Taiwan");
    }

    /** 中文省名 / 英文名 → ADIF CN_PROVINCE 两字母代码（TQSL/LoTW 使用代码，不写中文）。 */
    private static final Map<String, String> ADIF = new LinkedHashMap<>();

    static {
        ADIF.put("北京市", "BJ"); ADIF.put("北京", "BJ");
        ADIF.put("天津市", "TJ"); ADIF.put("天津", "TJ");
        ADIF.put("上海市", "SH"); ADIF.put("上海", "SH");
        ADIF.put("重庆市", "CQ"); ADIF.put("重庆", "CQ");
        ADIF.put("河北省", "HE"); ADIF.put("河北", "HE");
        ADIF.put("山西省", "SX"); ADIF.put("山西", "SX");
        ADIF.put("辽宁省", "LN"); ADIF.put("辽宁", "LN");
        ADIF.put("吉林省", "JL"); ADIF.put("吉林", "JL");
        ADIF.put("黑龙江省", "HL"); ADIF.put("黑龙江", "HL");
        ADIF.put("江苏省", "JS"); ADIF.put("江苏", "JS");
        ADIF.put("浙江省", "ZJ"); ADIF.put("浙江", "ZJ");
        ADIF.put("安徽省", "AH"); ADIF.put("安徽", "AH");
        ADIF.put("福建省", "FJ"); ADIF.put("福建", "FJ");
        ADIF.put("江西省", "JX"); ADIF.put("江西", "JX");
        ADIF.put("山东省", "SD"); ADIF.put("山东", "SD");
        ADIF.put("河南省", "HA"); ADIF.put("河南", "HA");
        ADIF.put("湖北省", "HB"); ADIF.put("湖北", "HB");
        ADIF.put("湖南省", "HN"); ADIF.put("湖南", "HN");
        ADIF.put("广东省", "GD"); ADIF.put("广东", "GD");
        ADIF.put("海南省", "HI"); ADIF.put("海南", "HI");
        ADIF.put("四川省", "SC"); ADIF.put("四川", "SC");
        ADIF.put("贵州省", "GZ"); ADIF.put("贵州", "GZ");
        ADIF.put("云南省", "YN"); ADIF.put("云南", "YN");
        ADIF.put("陕西省", "SN"); ADIF.put("陕西", "SN");
        ADIF.put("甘肃省", "GS"); ADIF.put("甘肃", "GS");
        ADIF.put("青海省", "QH"); ADIF.put("青海", "QH");
        ADIF.put("内蒙古自治区", "NM"); ADIF.put("内蒙古", "NM");
        ADIF.put("广西壮族自治区", "GX"); ADIF.put("广西", "GX");
        ADIF.put("西藏自治区", "XZ"); ADIF.put("西藏", "XZ");
        ADIF.put("宁夏回族自治区", "NX"); ADIF.put("宁夏", "NX");
        ADIF.put("新疆维吾尔自治区", "XJ"); ADIF.put("新疆", "XJ");
        ADIF.put("中国香港", "HK"); ADIF.put("香港", "HK"); ADIF.put("Hong Kong", "HK");
        ADIF.put("中国澳门", "MO"); ADIF.put("澳门", "MO"); ADIF.put("Macao", "MO");
        ADIF.put("中国台湾", "TW"); ADIF.put("台湾", "TW"); ADIF.put("Taiwan", "TW");
        // 英文短名也接受（Station 表单可能由用户填英文）
        EN.forEach((zh, en) -> ADIF.putIfAbsent(en, ADIF.get(zh)));
    }

    /** 中国省份 → ADIF CN_PROVINCE 代码；无法识别或跨区（“5 区”）返回 null。 */
    public static String adifCode(String province) {
        if (province == null || province.isBlank()) {
            return null;
        }
        String key = province.trim();
        if (key.matches("[A-Za-z]{2}")) {
            String code = key.toUpperCase(Locale.ROOT);
            // ADIF 3.1.8 的 CN_PROVINCE（DXCC 318）只列中国大陆 31 个省级行政区；
            // 港澳台是独立 DXCC 实体，不能写进 CN_PROVINCE。
            if ("HK".equals(code) || "MO".equals(code) || "TW".equals(code)) {
                return null;
            }
            return ADIF.containsValue(code) ? code : null;
        }
        // 英文省名可能来自外部 ADIF（JIANGXI），按忽略大小写查
        for (Map.Entry<String, String> e : ADIF.entrySet()) {
            if (e.getKey().equalsIgnoreCase(key)) {
                String c = e.getValue();
                return ("HK".equals(c) || "MO".equals(c) || "TW".equals(c)) ? null : c;
            }
        }
        String code = ADIF.get(key);
        if ("HK".equals(code) || "MO".equals(code) || "TW".equals(code)) {
            return null;
        }
        return code;
    }

    /** TQSL config.xml 里 CN_PROVINCE 的 zonemap：ITU 区在前，CQ 区在后。 */
    public record Zone(int itu, int cq) {
    }

    private static final Map<String, List<Zone>> ZONES = new LinkedHashMap<>();

    static {
        ZONES.put("AH", List.of(new Zone(44, 24)));
        ZONES.put("BJ", List.of(new Zone(44, 24)));
        ZONES.put("CQ", List.of(new Zone(43, 24)));
        ZONES.put("FJ", List.of(new Zone(44, 24)));
        ZONES.put("GD", List.of(new Zone(44, 24)));
        ZONES.put("GS", List.of(new Zone(43, 23)));
        ZONES.put("GX", List.of(new Zone(43, 24), new Zone(44, 24)));
        ZONES.put("GZ", List.of(new Zone(43, 24)));
        ZONES.put("HA", List.of(new Zone(44, 24)));
        ZONES.put("HB", List.of(new Zone(43, 24), new Zone(44, 24)));
        ZONES.put("HE", List.of(new Zone(44, 24)));
        ZONES.put("HI", List.of(new Zone(44, 24)));
        ZONES.put("HL", List.of(new Zone(33, 24)));
        ZONES.put("HN", List.of(new Zone(43, 24), new Zone(44, 24)));
        ZONES.put("JL", List.of(new Zone(33, 24), new Zone(44, 24)));
        ZONES.put("JS", List.of(new Zone(44, 24)));
        ZONES.put("JX", List.of(new Zone(44, 24)));
        ZONES.put("LN", List.of(new Zone(44, 24)));
        ZONES.put("NM", List.of(new Zone(33, 23), new Zone(43, 23), new Zone(44, 23)));
        ZONES.put("NX", List.of(new Zone(43, 23)));
        ZONES.put("QH", List.of(new Zone(42, 23), new Zone(43, 23)));
        ZONES.put("SC", List.of(new Zone(43, 24)));
        ZONES.put("SD", List.of(new Zone(44, 24)));
        ZONES.put("SH", List.of(new Zone(44, 24)));
        ZONES.put("SN", List.of(new Zone(43, 24)));
        ZONES.put("SX", List.of(new Zone(44, 24)));
        ZONES.put("TJ", List.of(new Zone(44, 24)));
        ZONES.put("XJ", List.of(new Zone(42, 23), new Zone(43, 23)));
        ZONES.put("XZ", List.of(new Zone(42, 23), new Zone(43, 23)));
        ZONES.put("YN", List.of(new Zone(43, 24)));
        ZONES.put("ZJ", List.of(new Zone(44, 24)));
    }

    /** ADIF 省份代码 → 中文省名；港澳台或未知代码返回 null。 */
    public static String zhOfCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String c = code.trim().toUpperCase(Locale.ROOT);
        if ("HK".equals(c) || "MO".equals(c) || "TW".equals(c)) {
            return null;
        }
        for (Map.Entry<String, String> e : ADIF.entrySet()) {
            if (c.equals(e.getValue()) && e.getKey().endsWith("省")
                    || c.equals(e.getValue()) && e.getKey().endsWith("市")
                    || c.equals(e.getValue()) && e.getKey().endsWith("自治区")) {
                return e.getKey();
            }
        }
        return null;
    }

    /** 中国（DXCC 318）默认 CQ / ITU 分区（cty.dat China 记录为 24/44）。 */
    public static int chinaCqZone() {
        return 24;
    }

    public static int chinaItuZone() {
        return 44;
    }

    /** 某省在 TQSL 中允许的 ITU/CQ 组合；省份无法识别时返回空列表。 */
    public static List<Zone> zonesOf(String province) {
        String code = adifCode(province);
        if (code == null) {
            return List.of();
        }
        return ZONES.getOrDefault(code, List.of());
    }

    /**
     * 选一个 TQSL 允许的 ITU/CQ 组合。
     *
     * <p>优先保留台站已有且合法的组合；否则取该省的第一个 zonemap。
     * 多组合的省（广西、湖北、湖南、吉林、内蒙古、青海、新疆、西藏）在 TQSL
     * 里都接受，取第一个合法值即可。</p>
     */
    public static Zone chooseZone(String province, Integer existingItu, Integer existingCq) {
        List<Zone> list = zonesOf(province);
        if (list.isEmpty()) {
            return null;
        }
        if (existingItu != null && existingCq != null) {
            for (Zone z : list) {
                if (z.itu() == existingItu && z.cq() == existingCq) {
                    return z;
                }
            }
        }
        return list.get(0);
    }

    private ChinaProvinces() {
    }

    /**
     * 从呼号推断省级行政区，供 {@code qso.state}（ADIF STATE）双写使用：
     * 港澳台返回实体名（「中国香港」等），与历史行为一致。
     *
     * @return 省级行政区全称（如「江西省」）；非中国呼号或无法判定时返回 {@code null}
     */
    public static String of(String callsign) {
        return resolve(callsign, true);
    }

    /**
     * 从呼号推断省级行政区，供 {@code qso.subdivision} 使用：
     * 与 {@link #of(String)} 的唯一区别是<b>港澳台返回 {@code null}</b>
     * —— 它们的 DXCC 实体本身就是地区，列表里再拼一次会重复。
     *
     * <p>跨区操作（`B4/N0CALL`、`N0CALL/5`）只回到「区」这一级——返回「5 区」这类值：
     * 一个区里有多个省，而呼号后缀字母是执照发号段，与操作地无关，不能据此硬指某个省。</p>
     *
     * @return 省级行政区全称（如「江西省」）或区标记（如「5 区」）；
     *         港澳台、非中国呼号或无法判定时返回 {@code null}
     */
    public static String ofTerritory(String callsign) {
        return resolve(callsign, false);
    }

    /** 省级行政区全称 → 英文短名；未知值返回 {@code null}。 */
    public static String enOf(String province) {
        if (province == null) {
            return null;
        }
        String key = province.trim();
        // 跨区操作只到「区」这一级：5 区 → Zone 5
        if (key.length() == 3 && key.endsWith(" 区") && Character.isDigit(key.charAt(0))) {
            return "Zone " + key.charAt(0);
        }
        return EN.get(key);
    }

    private static String resolve(String callsign, boolean includeSpecial) {
        String[] parts = split(callsign);
        String base = baseOf(callsign);
        if (base.length() < 3) {
            return null;
        }
        for (String[] sp : SPECIAL) {
            if (base.startsWith(sp[0])) {
                // 港澳台：state 仍写实体名，subdivision 留空（实体本身就是地区）
                return includeSpecial ? sp[1] : null;
            }
        }
        if (base.charAt(0) != 'B') {
            return null;
        }
        // 第二位起第一个出现的数字就是分区号（BA2AA / N0CALL / B1AA 都适用）
        int idx = 1;
        while (idx < base.length() && !Character.isDigit(base.charAt(idx))) {
            idx++;
        }
        if (idx >= base.length()) {
            return null;
        }
        int district = base.charAt(idx) - '0';
        // 后缀首字母：跳过数字后的第一个字母
        char first = 0;
        for (int i = idx + 1; i < base.length(); i++) {
            char c = base.charAt(i);
            if (Character.isLetter(c)) {
                first = c;
                break;
            }
        }
        if (first == 0) {
            return null;
        }
        String province = provinceOf(district, first);
        /*
         * 跨区操作（B4/N0CALL、N0CALL/5）：后缀只说明「在哪个区发射」，
         * 区里通常有两三个省，凭本体呼号的后缀字母硬指到某一个省是错的
         * （N0CALL 的 G 是黑龙江的发号段，不代表 5 区里的浙江）。
         * 所以 subdivision 只回到「区」这一级；state（ADIF STATE）仍写执照所在省。
         */
        int portable = portableDistrict(parts, base);
        if (!includeSpecial && portable >= 0 && portable != district) {
            return portable + " 区";
        }
        return province;
    }

    /** 分区号 + 后缀首字母 → 省级行政区；区间不覆盖时返回 {@code null}。 */
    private static String provinceOf(int district, char first) {
        for (Rule r : RULES) {
            if (r.district() == district && first >= r.from() && first <= r.to()) {
                return r.province();
            }
        }
        return null;
    }

    /**
     * 取「操作地分区号」：{@code /} 分段里长度为 1 的纯数字段（{@code /5}）。
     *
     * <p>多个出现时取最后一个（{@code N0CALL/5/QRP} → 5）。{@code /P}、{@code /M}、
     * {@code /QRP}、{@code /LH} 这类非纯数字段一律忽略。</p>
     *
     * @return 0~9；没有纯数字后缀时返回 -1
     */
    private static int portableDistrict(String[] parts, String base) {
        for (int i = parts.length - 1; i >= 1; i--) {
            String seg = parts[i];
            if (seg.equals(base)) {
                continue;
            }
            if (seg.length() == 1 && Character.isDigit(seg.charAt(0))) {
                return seg.charAt(0) - '0';
            }
        }
        // 前缀式：B5/N0CALL —— 第一段是「B + 分区号」，表示在 5 区操作
        if (parts.length >= 2) {
            String head = parts[0];
            if (head.length() == 2 && head.charAt(0) == 'B' && Character.isDigit(head.charAt(1))) {
                return head.charAt(1) - '0';
            }
        }
        return -1;
    }

    private static String[] split(String callsign) {
        if (callsign == null) {
            return new String[0];
        }
        String call = callsign.trim().toUpperCase(Locale.ROOT);
        if (call.isEmpty()) {
            return new String[0];
        }
        return call.split("/");
    }

    /**
     * 取主呼号段：去掉 {@code /P}、{@code /5} 之类的操作地后缀。
     * 优先保留"含数字且以 B 开头"的那一段（{@code N0CALL/5} → {@code N0CALL}）。
     */
    static String baseOf(String callsign) {
        if (callsign == null) {
            return "";
        }
        String call = callsign.trim().toUpperCase(Locale.ROOT);
        if (call.isEmpty()) {
            return "";
        }
        String[] parts = call.split("/");
        for (String p : parts) {
            if (p.length() >= 3 && p.charAt(0) == 'B' && p.matches(".*\\d.*")) {
                return p;
            }
        }
        return parts[0];
    }

    /** 该 DXCC 实体是否属于中国（含港澳台）。 */
    public static boolean isChinaFamily(String entity) {
        if (entity == null) {
            return false;
        }
        String e = entity.trim();
        return e.equals("China") || e.equals("中国")
                || e.equals("中国台湾") || e.equals("中国香港") || e.equals("中国澳门")
                || e.equals("Taiwan") || e.equals("Hong Kong") || e.equals("Macao") || e.equals("Macau");
    }
}
