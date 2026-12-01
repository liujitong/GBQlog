package xyz.mlxkj.gbqlog.util;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 请求体分流：JSON / 表单 / 查询参数。
 *
 * <p>钉死一条：官方 Wavelog 两种编码都收，所以我们两种都要收。
 * 只认 JSON 会让 curl 脚本与 PHP 网关在换站后静默失效。</p>
 */
class WavelogBodyTest {

    private static MockHttpServletRequest request(String contentType) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/index.php/api/qso");
        if (contentType != null) {
            req.setContentType(contentType);
        }
        return req;
    }

    @Test
    @DisplayName("JSON 正常解析")
    void jsonBody() {
        JsonNode node = WavelogBody.parse(
                "{\"key\":\"gbq_x\",\"station_profile_id\":7,\"string\":\"<EOH>\"}",
                request("application/json;charset=UTF-8"));
        assertEquals("gbq_x", node.get("key").asText());
        assertEquals(7, node.get("station_profile_id").asInt());
    }

    @Test
    @DisplayName("表单与 JSON 得到同样的字段")
    void formBody() {
        JsonNode node = WavelogBody.parse(
                "key=gbq_x&station_profile_id=7&type=adif&string=%3CEOH%3E",
                request("application/x-www-form-urlencoded"));
        assertEquals("gbq_x", node.get("key").asText());
        assertEquals("7", node.get("station_profile_id").asText(), "表单值都是字符串，asLong 负责转换");
        assertEquals("<EOH>", node.get("string").asText(), "URL 编码要还原");
    }

    @Test
    @DisplayName("PHP 数组：a[] 与 a[0] 都还原成 JSON 数组")
    void phpArrays() {
        JsonNode list = WavelogBody.parse(
                "field_ids%5B%5D=1&field_ids%5B%5D=2", // field_ids[]=1&field_ids[]=2
                request("application/x-www-form-urlencoded"));
        assertTrue(list.get("field_ids").isArray(), list.toString());
        assertEquals(2, list.get("field_ids").size());

        JsonNode indexed = WavelogBody.parse(
                "station_id[0]=1&station_id[1]=2",
                request("application/x-www-form-urlencoded"));
        assertTrue(indexed.get("station_id").isArray(), indexed.toString());
        assertEquals("2", indexed.get("station_id").get(1).asText());
    }

    @Test
    @DisplayName("空格与加号：ADIF 里的空格不能变成 +")
    void plusSign() {
        JsonNode node = WavelogBody.parse(
                "name=BG5IOW+TEST&raw=a%2Bb",
                request("application/x-www-form-urlencoded"));
        assertEquals("BG5IOW TEST", node.get("name").asText(), "+ 在表单里就是空格");
        assertEquals("a+b", node.get("raw").asText(), "%2B 才是真正的加号");
    }

    @Test
    @DisplayName("没有正文时退回查询参数，坏 JSON 返回 null")
    void fallbacks() {
        MockHttpServletRequest query = request(null);
        query.setParameter("callsign", "JA1ABC");
        assertEquals("JA1ABC", WavelogBody.parse(null, query).get("callsign").asText());

        assertNull(WavelogBody.parse(null, request("application/json")), "空体交给调用方报 400");
        assertNull(WavelogBody.parse("{not json", request("application/json")), "坏 JSON 也要 400");
        assertNull(WavelogBody.parse("", request("application/x-www-form-urlencoded")));
    }
}
