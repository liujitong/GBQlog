package xyz.mlxkj.gbqlog.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/**
 * Wavelog 兼容接口的请求体解析。
 *
 * <p><b>为什么不能只用 {@code @RequestBody JsonNode}</b>：Wavelog 的
 * {@code API_Controller::_parse_request()} 是「先读 {@code $this->input->post()}，
 * 读不到再解析裸 JSON」。也就是说官方服务器<b>两种都收</b>：
 * {@code application/json} 和 {@code application/x-www-form-urlencoded}。</p>
 *
 * <p>而现成的第三方客户端里，PHP 写的网关、shell 里 {@code curl --data-urlencode}
 * 的脚本、部分安卓记录 App 发的是表单；只认 JSON 会让它们在我们这里 400，
 * 但换成真 Wavelog 又能用 —— 这就不叫"兼容"了。</p>
 *
 * <p>所以统一在 controller 里收裸字符串，由这里按 Content-Type 分流。
 * 表单里的 <b>PHP 数组写法</b>{@code station_id[]=1&station_id[]=2}
 * 也会还原成 JSON 数组，因为 Wavelog 的导出接口正是这么收多个台站的。</p>
 */
public final class WavelogBody {

    private static final ObjectMapper JSON = new ObjectMapper();

    private WavelogBody() {
    }

    /**
     * 把请求体解析成 JSON。
     *
     * @param raw     已读出的裸请求体（可能为 {@code null}）
     * @param request 用于取 Content-Type 与查询参数兜底
     * @return JSON 节点；<b>没有可用内容时返回 {@code null}</b>，
     *         让调用方沿用原来的「400 wrong JSON」分支
     */
    public static JsonNode parse(String raw, HttpServletRequest request) {
        String contentType = request == null ? "" : Texts.orEmpty(request.getContentType());
        boolean jsonish = contentType.toLowerCase(Locale.ROOT).contains("json");

        if (raw != null && !raw.isBlank()) {
            if (jsonish) {
                return readJson(raw);
            }
            // 表单：自己解，不要依赖 getParameterMap —— 流已被 Spring 读走，
            // 容器再解析表单体只会得到空 Map。
            ObjectNode form = readForm(raw);
            return form.isEmpty() ? null : form;
        }
        // 无正文（例如 GET）：退回查询参数，便于 ?callsign=xxx 这类调用
        if (request != null) {
            ObjectNode query = fromParameters(request.getParameterMap());
            if (!query.isEmpty()) {
                return query;
            }
        }
        return null;
    }

    private static JsonNode readJson(String raw) {
        try {
            return JSON.readTree(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private static ObjectNode readForm(String raw) {
        ObjectNode out = JSON.createObjectNode();
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            put(out, decode(key), decode(value));
        }
        return out;
    }

    private static ObjectNode fromParameters(Map<String, String[]> params) {
        ObjectNode out = JSON.createObjectNode();
        if (params == null) {
            return out;
        }
        for (Map.Entry<String, String[]> e : params.entrySet()) {
            String[] values = e.getValue();
            if (values == null || values.length == 0) {
                continue;
            }
            if (values.length == 1) {
                put(out, e.getKey(), values[0]);
            } else {
                for (String v : values) {
                    put(out, e.getKey(), v);
                }
            }
        }
        return out;
    }

    /**
     * 写入一个键值，识别 PHP 的数组写法并累积成数组。
     *
     * <p>{@code a[]=1&a[]=2}（追加）与 {@code a[0]=1&a[1]=2}（带下标）都要还原成
     * {@code [1,2]} —— PHP 的 {@code $this->input->post('a')} 两种写法拿到的是同一个数组，
     * 客户端写哪种都有。同名标量键再次出现时，之前的标量会被提升为数组首元素。</p>
     */
    private static void put(ObjectNode out, String rawKey, String value) {
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isEmpty()) {
            return;
        }
        boolean list = false;
        int bracket = key.indexOf('[');
        if (bracket > 0 && key.endsWith("]")) {
            key = key.substring(0, bracket);
            list = true;
        }
        JsonNode existing = out.get(key);
        if (existing == null) {
            if (list) {
                out.putArray(key).add(value);
            } else {
                out.put(key, value);
            }
            return;
        }
        ArrayNode array;
        if (existing.isArray()) {
            array = (ArrayNode) existing;
        } else {
            array = out.putArray(key);
            array.add(existing);
        }
        array.add(value);
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }
}
