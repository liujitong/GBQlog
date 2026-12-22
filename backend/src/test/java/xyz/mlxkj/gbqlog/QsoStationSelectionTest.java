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

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogstation;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class QsoStationSelectionTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("手动 QSO 必须使用所选台站；换台站后呼号/QTH/网格跟随新台站，设备保持")
    void selectedStationIsPersistedAndChangePropagates() throws Exception {
        String token = login();
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2STA"), token).path("code").asInt());

        long station1 = station(token, "一号台", "BG2STA", null, "OL78VR", "一号 QTH");
        long station2 = station(token, "二号台", "BG2STA", "5", "PM95", "二号 QTH");
        long logbookId = call(HttpMethod.GET, "/api/logbooks", null, token)
                .path("data").get(0).path("id").asLong();

        JsonNode device = call(HttpMethod.POST, "/api/devices", Map.of(
                "dno", "D-STA-1", "name", "测试设备", "deviceType", "HF", "powerWatts", 100), token);
        assertEquals(200, device.path("code").asInt(), device.toString());
        long deviceId = device.path("data").path("id").asLong();

        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("stationId", station2);
        qso.put("deviceId", deviceId);
        qso.put("callsign", "JA1STA");
        qso.put("mode", "FT8");
        qso.put("qsoTimeUtc", "2026-12-11T04:00:00");
        qso.put("freqMhz", 14.074);
        qso.put("grid", "PM95");
        qso.put("rstSent", "59");
        qso.put("rstRecv", "59");
        qso.put("txPower", 100);
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, created.path("code").asInt(), created.toString());
        JsonNode q = created.path("data");
        assertEquals(station2, q.path("stationId").asLong(), "必须保存所选台站");
        assertEquals("5/BG2STA", q.path("stationCallsign").asText(), "呼号应带新台站前缀");
        assertEquals("5/BG2STA", q.path("operatorCallsign").asText());
        assertEquals("二号 QTH", q.path("stationQth").asText());
        assertEquals("PM95", q.path("stationGrid").asText());
        long qsoId = q.path("id").asLong();

        qso.put("stationId", station1);
        JsonNode updated = call(HttpMethod.PUT, "/api/qso/" + qsoId, qso, token);
        assertEquals(200, updated.path("code").asInt(), updated.toString());
        JsonNode u = updated.path("data");
        assertEquals(station1, u.path("stationId").asLong());
        assertEquals("BG2STA", u.path("stationCallsign").asText());
        assertEquals("BG2STA", u.path("operatorCallsign").asText());
        assertEquals("一号 QTH", u.path("stationQth").asText());
        assertEquals("OL78VR", u.path("stationGrid").asText());
        assertEquals(deviceId, u.path("deviceId").asLong(), "切换台站不应清掉设备");

        // 已折叠台站不能再接收新 QSO
        assertEquals(200, call(HttpMethod.PUT, "/api/stations/" + station2 + "/archive?archived=true", null, token)
                .path("code").asInt());
        Map<String, Object> blocked = new HashMap<>(qso);
        blocked.put("stationId", station2);
        JsonNode rejected = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", blocked, token);
        assertEquals(400, rejected.path("code").asInt(), "折叠台站必须拒绝");

        // 编辑历史 QSO：当前台站/设备已被折叠时，允许保留原值保存（只是不能再换选它们）。
        assertEquals(200, call(HttpMethod.PUT, "/api/stations/" + station1 + "/archive?archived=true", null, token)
                .path("code").asInt());
        assertEquals(200, call(HttpMethod.PUT, "/api/devices/" + deviceId + "/archive?archived=true", null, token)
                .path("code").asInt());
        Map<String, Object> keepArchived = new HashMap<>(qso);
        keepArchived.put("stationId", station1);
        keepArchived.put("deviceId", deviceId);
        JsonNode kept = call(HttpMethod.PUT, "/api/qso/" + qsoId, keepArchived, token);
        assertEquals(200, kept.path("code").asInt(), kept.toString());
        assertEquals(station1, kept.path("data").path("stationId").asLong());
        assertEquals(deviceId, kept.path("data").path("deviceId").asLong());
    }

    private long station(String token, String name, String base, String prefix,
                         String grid, String qth) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("callsign", prefix == null ? base : base + "/" + prefix);
        body.put("baseCallsign", base);
        body.put("callsignPrefix", prefix);
        body.put("grid", grid);
        body.put("qth", qth);
        JsonNode res = call(HttpMethod.POST, "/api/stations", body, token);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("id").asLong();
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
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP " + res.getStatusCode());
        return json.readTree(res.getBody());
    }
}
