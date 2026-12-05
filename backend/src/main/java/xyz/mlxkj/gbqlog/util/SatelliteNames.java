package xyz.mlxkj.gbqlog.util;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 卫星名称归一：CelesTrak / 老日志里的完整名称 → LoTW 使用的短标识。
 *
 * <p>LoTW 的 SAT_NAME 认的是 {@code ARISS}、{@code AO-73}、{@code SO-50}
 * 这种标识，而不是 CelesTrak 的 {@code ISS (ZARYA)}、
 * {@code FUNCUBE-1 (AO-73)} 全名。这里在数据写入/导出时统一转换，不改历史数据。</p>
 */
public final class SatelliteNames {

    private static final Pattern PAREN_CODE = Pattern.compile("\\(([A-Z]{2,4}-?\\d+[A-Z]?)\\)");

    private static final Map<String, String> EXACT = Map.ofEntries(
            Map.entry("ISS", "ARISS"),
            Map.entry("ISS (ZARYA)", "ARISS"),
            Map.entry("ISS(ZARYA)", "ARISS"),
            Map.entry("RADFXSAT (FOX-1B)", "AO-91"),
            Map.entry("RADFXSAT-2 (FOX-1E)", "AO-109"),
            Map.entry("FOX-1D", "AO-92"),
            Map.entry("FOX-1CLIFF", "AO-95"),
            Map.entry("RS-44 & BREEZE-KM R/B", "RS-44"),
            Map.entry("CAS-2T & KS-1Q", "CAS-2T"),
            Map.entry("XW-3 (CAS-9)", "XW-3"),
            Map.entry("GREENCUBE (IO-117)", "IO-117"),
            Map.entry("OSCAR 7 (AO-7)", "AO-7"),
            Map.entry("SAUDISAT 1C (SO-50)", "SO-50"),
            Map.entry("JAS-2 (FO-29)", "FO-29"),
            Map.entry("FUNCUBE-1 (AO-73)", "AO-73"),
            Map.entry("FOX-1A (AO-85)", "AO-85")
    );

    private SatelliteNames() {
    }

    /** 返回 LoTW 风格的卫星标识；无法识别时返回原值（去首尾空白）。 */
    public static String canonical(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        String raw = name.trim();
        String key = raw.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        String exact = EXACT.get(key);
        if (exact != null) {
            return exact;
        }
        Matcher m = PAREN_CODE.matcher(key);
        if (m.find()) {
            String code = m.group(1);
            // FOX-1B 这类括号不是 LoTW 标识，交给上面的显式映射；
            // 其他 (AO-73)/(SO-50)/(IO-117) 的括号内容就是 LoTW 标识。
            if (!code.startsWith("FOX-")) {
                return code;
            }
        }
        if (key.startsWith("ISS ")) {
            return "ARISS";
        }
        if (key.equals("ARISS") || key.matches("[A-Z]{2,4}-?\\d+[A-Z]?")) {
            return key;
        }
        return raw;
    }

    /** 是否是可以提交给 LoTW 的短标识（仅用于展示/提示）。 */
    public static boolean looksLikeLotw(String name) {
        return canonical(name) != null && canonical(name).matches("[A-Z0-9]{2,6}-?\\d+[A-Z]?|ARISS");
    }
}