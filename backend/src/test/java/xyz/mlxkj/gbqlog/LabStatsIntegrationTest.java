package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import xyz.mlxkj.gbqlog.service.AppSettingService;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.79 通联实验室（实验功能）端到端测试：
 * 活动日历 / 连续天数、时段热力图、DXCC 时间线、奖项进度、成就徽章，
 * 以及全盘统计新增的活跃天数、配置缓存写入失效。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqloglab;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class LabStatsIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AppSettingService appSettingService;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("通联实验室：聚合数据、成就、时间线、奖项与权限边界")
    void labStatsAggregates() throws Exception {
        JsonNode anonymous = call(HttpMethod.GET, "/api/stats/lab", null, null);
        assertTrue(anonymous.path("code").asInt() == 401 || anonymous.path("code").asInt() == 403,
                anonymous.toString());

        String token = login();
        JsonNode cs = call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2LAB"), token);
        assertEquals(200, cs.path("code").asInt(), cs.toString());
        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "实验室测试台");
        stationBody.put("callsign", "BG2LAB");
        stationBody.put("grid", "PN47LR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", stationBody, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        long stationId = station.path("data").path("id").asLong();
        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        long logbookId = logbooks.path("data").get(0).path("id").asLong();

        createQso(token, logbookId, stationId, "JA1XYZ", "FT8", "2026-12-01T10:00:00", 14.074, "PN95",
                Map.of("qslRcvd", "Y", "potaRef", "CN-0954"));
        createQso(token, logbookId, stationId, "W1AW", "SSB", "2026-12-02T11:00:00", 14.2, "FN31",
                Map.of("state", "CT", "iota", "NA-026", "lotwRcvd", "Y"));

        JsonNode res = call(HttpMethod.GET, "/api/stats/lab", null, token);
        assertEquals(200, res.path("code").asInt(), res.toString());
        JsonNode d = res.path("data");

        assertEquals(2, d.path("total").asInt());
        assertEquals(2, d.path("activeDays").asInt());
        assertEquals(2, d.path("dxccTimeline").path("total").asInt());

        // 活动日历：固定 365 天；两天连续 → 最长连续 2
        assertEquals(365, d.path("activity").path("days").size());
        assertEquals(2, d.path("activity").path("longestStreak").asInt());
        assertEquals(1, d.path("activity").path("bestDay").path("count").asInt());

        // 波段 × 时段：只有 20m 一个波段，24 个小时格
        JsonNode hb = d.path("hourBand");
        assertEquals(1, hb.path("bands").size());
        assertEquals("20m", hb.path("bands").get(0).asText());
        assertEquals(24, hb.path("cells").size());
        assertEquals(2, hb.path("hourTotals").get(10).asInt() + hb.path("hourTotals").get(11).asInt());

        // DXCC 时间线：按首通时间升序，带中文名与国旗
        JsonNode first = d.path("dxccTimeline").path("items").get(0);
        assertEquals("Japan", first.path("country").asText());
        assertEquals("2026-12-01", first.path("firstDate").asText());
        assertFalse(first.path("flag").asText().isBlank());

        // 奖项：DXCC 已确认 2（QSL 与 LoTW 各 1）；WAS 1 州；WAZ 按呼号解析分区 ≥1；IOTA/POTA 各 1
        Map<String, JsonNode> awards = new HashMap<>();
        d.path("awards").forEach(a -> awards.put(a.path("id").asText(), a));
        assertEquals(2, awards.get("dxcc").path("value").asInt());
        assertTrue(awards.get("dxcc").path("extra").asText().contains("已通联 2"));
        assertEquals(1, awards.get("was").path("value").asInt());
        assertTrue(awards.get("waz").path("value").asInt() >= 1);
        assertEquals(1, awards.get("iota").path("value").asInt());
        assertEquals(1, awards.get("pota").path("value").asInt());
        assertEquals(10, d.path("awards").size());

        // 成就：12 个，首通/十国未达成，LoTW 已达成
        assertEquals(12, d.path("achievements").size());
        Map<String, JsonNode> ach = new HashMap<>();
        d.path("achievements").forEach(a -> ach.put(a.path("id").asText(), a));
        assertTrue(ach.get("first_qso").path("achieved").asBoolean());
        assertFalse(ach.get("dxcc_10").path("achieved").asBoolean());
        assertTrue(ach.get("lotw_1").path("achieved").asBoolean());

        // 全盘统计新增 activeDays 且与实验室一致
        JsonNode all = call(HttpMethod.GET, "/api/stats/all", null, token);
        assertEquals(2, all.path("data").path("activeDays").asInt());
        assertEquals(0, all.path("data").path("qsoTotal").asInt() - 2);
    }

    @Test
    @DisplayName("配置缓存：写入/删除立即失效")
    void settingCacheInvalidates() {
        appSettingService.put("test.lab.cache", "v1");
        assertEquals("v1", appSettingService.get("test.lab.cache"));
        appSettingService.put("test.lab.cache", "v2");
        assertEquals("v2", appSettingService.get("test.lab.cache"));
        appSettingService.remove("test.lab.cache");
        assertNull(appSettingService.get("test.lab.cache"));
    }

    private void createQso(String token, long logbookId, long stationId, String callsign, String mode,
                           String time, double freq, String grid, Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("logbookId", logbookId);
        body.put("stationId", stationId);
        body.put("callsign", callsign);
        body.put("mode", mode);
        body.put("qsoTimeUtc", time);
        body.put("freqMhz", freq);
        body.put("rstSent", "599");
        body.put("rstRecv", "599");
        body.put("txPower", 100);
        body.put("grid", grid);
        body.putAll(extra);
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", body, token);
        assertEquals(200, created.path("code").asInt(), created.toString());
        assertNotNull(created.path("data").path("id"));
    }

    private String login() throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/auth/login",
                Map.of("username", "admin", "password", "admin123", "encrypted", false), null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("accessToken").asText();
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}