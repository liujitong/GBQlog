package xyz.mlxkj.gbqlog.util;

/**
 * 业余无线电呼号的「本体 + 前后缀」处理。
 *
 * <p>同一个执照呼号在不同地点操作时写法不同：</p>
 * <ul>
 *   <li>江西示例城市示例湿地公园 / 示例大学 → {@code N0CALL/5}（后缀 5）</li>
 *   <li>便携操作 → {@code N0CALL/P}，移动操作 → {@code N0CALL/M}</li>
 *   <li>个别国家用前缀写法 → {@code 5/N0CALL}</li>
 * </ul>
 *
 * <p>但执照呼号本体始终只有一个（{@code N0CALL}）。GBQlog 是单呼号独立使用的系统，
 * 所以<strong>日志簿按本体归一本</strong>，前后缀只是台站上的配置，
 * 在 QSO 落库时才拼成实际使用的完整呼号。</p>
 */
public final class Callsigns {

    private Callsigns() {
    }

    /**
     * 呼号的三个组成部分。
     *
     * @param base   执照呼号本体，如 {@code N0CALL}
     * @param prefix 规范化后的前缀，形如 {@code 5/}；无前缀为 {@code null}
     * @param suffix 规范化后的后缀，形如 {@code /5}；无后缀为 {@code null}
     */
    public record Affix(String base, String prefix, String suffix) {

        /** 完整生效呼号：{@code 前缀 + 本体 + 后缀}。 */
        public String full() {
            return Texts.orEmpty(prefix) + Texts.orEmpty(base) + Texts.orEmpty(suffix);
        }
    }

    /** 从完整呼号拆出本体与后缀（历史数据升级用）。 */
    public static Affix of(String full) {
        return new Affix(Texts.baseCallsign(full), null, Texts.suffixOf(full));
    }
}
