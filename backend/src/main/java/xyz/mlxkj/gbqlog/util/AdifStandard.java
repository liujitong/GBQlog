package xyz.mlxkj.gbqlog.util;

import java.util.Locale;

/**
 * ADIF 字段值归一化。
 *
 * <p>数据库允许手工录入/第三方导入，值可能是 {@code 20M}、{@code usb}、
 * {@code YES} 这类非标准写法。导出 ADIF 与 LoTW 签名前统一收敛到 ADIF 3.1.8
 * 的枚举口径；只处理“有明确标准值”的字段，未知值保留但统一大写/去空格。</p>
 */
public final class AdifStandard {

    private AdifStandard() {
    }

    /** ADIF BAND：小写、无空格（20m / 70cm）。 */
    public static String band(String v) {
        return v == null || v.isBlank() ? null : v.trim().toLowerCase(Locale.ROOT);
    }

    /** ADIF MODE / SUBMODE：大写；PHONE 归一到 SSB。 */
    public static String mode(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        String s = v.trim().toUpperCase(Locale.ROOT);
        return "PHONE".equals(s) ? "SSB" : s;
    }

    public static String submode(String v) {
        return v == null || v.isBlank() ? null : v.trim().toUpperCase(Locale.ROOT);
    }

    /** QSL_SENT / QSL_RCVD / LOTW_QSL_* / EQSL_QSL_* 的 Y/N/R/Q/I 枚举。 */
    public static String qslStatus(String v, String fallback) {
        if (v == null || v.isBlank()) {
            return fallback;
        }
        String s = v.trim().toUpperCase(Locale.ROOT);
        if ("YES".equals(s) || "TRUE".equals(s)) {
            return "Y";
        }
        if ("NO".equals(s) || "FALSE".equals(s)) {
            return "N";
        }
        return switch (s) {
            case "Y", "N", "R", "Q", "I" -> s;
            default -> fallback;
        };
    }

    /** QSL_SENT_VIA / QSL_RCVD_VIA 的 B/D/E/M 枚举；H 是历史直邮写法。 */
    public static String via(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        return switch (v.trim().toUpperCase(Locale.ROOT)) {
            case "H", "D", "DIRECT", "直邮" -> "D";
            case "B", "BUREAU", "卡片局" -> "B";
            case "E", "ELECTRONIC", "电子" -> "E";
            case "M", "MANAGER", "管理员" -> "M";
            default -> v.trim().toUpperCase(Locale.ROOT);
        };
    }

    /** PROP_MODE：有卫星名时按 ARRL 要求强制 SAT。 */
    public static String propMode(String v, String satName) {
        if (satName != null && !satName.isBlank()) {
            return "SAT";
        }
        return v == null || v.isBlank() ? null : v.trim().toUpperCase(Locale.ROOT);
    }

    /** STATE：中国实体写 ADIF 两字母省份代码，其它实体去空格大写。 */
    public static String state(String country, String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        if (ChinaProvinces.isChinaFamily(country)) {
            // CN_PROVINCE 只认大陆 31 个省级行政区；港澳台等返回 null，不写非法 STATE
            return ChinaProvinces.adifCode(state);
        }
        return state.trim().toUpperCase(Locale.ROOT);
    }

    public static String satName(String v) {
        return v == null || v.isBlank() ? null : SatelliteNames.canonical(v.trim().toUpperCase(Locale.ROOT));
    }
}