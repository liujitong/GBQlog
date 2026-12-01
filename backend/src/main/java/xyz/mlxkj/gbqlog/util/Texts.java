package xyz.mlxkj.gbqlog.util;

import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * 字符串处理统一入口。
 *
 * <p>这些方法此前在 {@code AdifService}、{@code LotwService}、{@code LotwSigner}、
 * {@code QsoService}、{@code StationService} 里各自复制了一份
 * （{@code upper} 五份、{@code truncate} 三份、{@code nvl} 两份），改一处就得改五处。
 * 这里收拢成唯一实现，其余类改为委托。</p>
 *
 * <p>空白判断直接用 Spring 自带的 {@link StringUtils#hasText}，不再自己写。</p>
 */
public final class Texts {

    private Texts() {
    }

    /** 有非空白内容。等价于 {@code !isBlank(v)}，null 视为没有。 */
    public static boolean hasText(String v) {
        return StringUtils.hasText(v);
    }

    /** 去首尾空白并转大写；空白输入返回 {@code null}（而不是空串），便于落库时统一为 NULL。 */
    public static String upper(String v) {
        return StringUtils.hasText(v) ? v.trim().toUpperCase(Locale.ROOT) : null;
    }

    /** 去首尾空白并转小写；空白输入返回 {@code null}。 */
    public static String lower(String v) {
        return StringUtils.hasText(v) ? v.trim().toLowerCase(Locale.ROOT) : null;
    }

    /** 去首尾空白；空白输入返回 {@code null}。 */
    public static String trim(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }

    /** 空白时取默认值。 */
    public static String nvl(String v, String fallback) {
        return StringUtils.hasText(v) ? v : fallback;
    }

    /** 空白时取空串（拼接签名串、ADIF 字段时用）。 */
    public static String orEmpty(String v) {
        return v == null ? "" : v;
    }

    /**
     * 超长截断。
     *
     * @param v   原值，null 直接返回 null
     * @param max 最大长度
     */
    public static String truncate(String v, int max) {
        if (v == null) {
            return null;
        }
        return v.length() <= max ? v : v.substring(0, max);
    }

    /** 先去首尾空白再截断；空白输入返回 {@code null}。 */
    public static String trimTo(String v, int max) {
        String s = trim(v);
        return s == null ? null : truncate(s, max);
    }

    // ---------- 呼号本体 + 前后缀 ----------

    /**
     * 把前缀补成 {@code "5/"} 这种形式：使用者多半只会填 {@code 5}。
     *
     * @return 空白输入返回 {@code null}；否则保证以 {@code /} 结尾
     */
    public static String normalizePrefix(String v) {
        String s = upper(v);
        if (s == null) {
            return null;
        }
        return s.endsWith("/") ? s : s + "/";
    }

    /**
     * 把后缀补成 {@code "/5"} 这种形式：使用者多半只会填 {@code 5} 或 {@code P}。
     *
     * @return 空白输入返回 {@code null}；否则保证以 {@code /} 开头
     */
    public static String normalizeSuffix(String v) {
        String s = upper(v);
        if (s == null) {
            return null;
        }
        return s.startsWith("/") ? s : "/" + s;
    }

    /**
     * 拼出实际使用的完整呼号：{@code 前缀 + 本体 + 后缀}。
     *
     * <p>前后缀都留空时就是执照呼号本体本身（例如 {@code N0CALL}）；
     * 台站在江西示例城市示例湿地公园、示例大学操作时配后缀 {@code 5}，
     * 得到 {@code N0CALL/5}。</p>
     */
    public static String composeCallsign(String base, String prefix, String suffix) {
        String b = upper(base);
        if (b == null) {
            return null;
        }
        return orEmpty(normalizePrefix(prefix)) + b + orEmpty(normalizeSuffix(suffix));
    }

    /**
     * 从完整呼号里剥出执照呼号本体（去掉 {@code /} 及其后的后缀）。
     *
     * <p>只处理后缀形态（{@code N0CALL/5}）。前缀形态（{@code 5/N0CALL}）极少见，
     * 这里原样返回，避免把本体误判成 {@code 5}。</p>
     */
    public static String baseCallsign(String full) {
        String s = upper(full);
        if (s == null || !s.contains("/")) {
            return s;
        }
        String head = s.substring(0, s.indexOf('/'));
        return hasText(head) ? head : s;
    }

    /**
     * 从完整呼号里剥出后缀部分（含斜杠），如 {@code N0CALL/5 -> /5}。
     *
     * <p>用于把历史数据「完整呼号」升级成「本体 + 前后缀」两份配置。</p>
     */
    public static String suffixOf(String full) {
        String s = upper(full);
        if (s == null) {
            return null;
        }
        int i = s.indexOf('/');
        return i >= 0 ? s.substring(i) : null;
    }
}
