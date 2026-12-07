package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 导入保真度：ADIF 里的「这条 QSO 当时到底怎么发的」不能被台站默认值冲掉。
 *
 * <p>真实场景是 TX-5DR / WSJT-X 把同一次远征里的 {@code BG2ABC} 与 {@code BG2ABC/5}
 * 写进同一个文件。1.13.0 之前 {@code insertBatchItem} 无条件用台站呼号覆盖，
 * 导致 8 条 {@code /5} 通联被并进本台呼号：LoTW 会按错的证书签名、导出的 ADIF 也不再是原始记录。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogfidelity;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.public-base-url=http://127.0.0.1:8093",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class ImportFidelityTest {

    private static final String BASE_CALL = "BG2FID";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("ADIF 的 STATION_CALLSIGN / MY_GRIDSQUARE 逐条保留，默认值只补空")
    void keepsPerQsoStationCallsignAndGrid() throws Exception {
        String admin = login();
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", BASE_CALL), admin).path("code").asInt());

        Map<String, Object> st = new HashMap<>();
        st.put("name", BASE_CALL + " 主场");
        st.put("callsign", BASE_CALL);
        st.put("grid", "OL78TQ");
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, admin);
        assertEquals(200, station.path("code").asInt(), station.toString());
        assertEquals(318, station.path("data").path("dxcc").asInt(),
                "建台站时要用完整呼号回填 DXCC 编号，不能只有国家名");
        long stationId = station.path("data").path("id").asLong();

        long bookId = -1;
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, admin).path("data")) {
            if (BASE_CALL.equals(n.path("callsign").asText())) {
                bookId = n.path("id").asLong();
            }
        }
        assertTrue(bookId > 0, "建台站应自动建一本日志簿");

        // 三条：/5 操作、本台、以及完全不写 STATION_CALLSIGN 的（应落默认值）
        String adif = "ADIF 3.1.4\n<EOH>\n"
                + "<CALL:7>JA1FIDX<QSO_DATE:8>20261130<TIME_ON:6>101500<BAND:3>15m<MODE:3>FT8"
                + "<RST_SENT:3>-10<RST_RCVD:3>-12<STATION_CALLSIGN:8>BG2FID/5"
                + "<MY_GRIDSQUARE:6>OL78TQ<OPERATOR:8>BG2FID/5<EOR>\n"
                + "<CALL:7>JA1FIDY<QSO_DATE:8>20261130<TIME_ON:6>101600<BAND:3>20m<MODE:3>FT8"
                + "<RST_SENT:3>-10<RST_RCVD:3>-12<STATION_CALLSIGN:6>BG2FID<EOR>\n"
                + "<CALL:7>JA1FIDZ<QSO_DATE:8>20261130<TIME_ON:6>101700<BAND:3>40m<MODE:3>FT8"
                + "<RST_SENT:3>-10<RST_RCVD:3>-12<EOR>\n";

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(adif.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "fidelity.adi";
            }
        });
        // 故意同时传默认呼号：文件里写明的值必须赢
        form.add("stationId", String.valueOf(stationId));
        form.add("stationCallsign", BASE_CALL);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(admin);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + bookId + "/adif/import",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        JsonNode body = json.readTree(res.getBody());
        assertEquals(200, body.path("code").asInt(), body.toString());
        assertEquals(3, body.path("data").path("imported").asInt(), body.toString());

        // 逐条核对：/5 保留、本台保留、未写的那条回落到台站
        assertEquals(BASE_CALL + "/5", jdbc.queryForObject(
                "SELECT station_callsign FROM qso WHERE logbook_id = ? AND callsign = 'JA1FIDX'",
                String.class, bookId));
        assertEquals(BASE_CALL, jdbc.queryForObject(
                "SELECT station_callsign FROM qso WHERE logbook_id = ? AND callsign = 'JA1FIDY'",
                String.class, bookId));
        assertEquals(BASE_CALL, jdbc.queryForObject(
                "SELECT station_callsign FROM qso WHERE logbook_id = ? AND callsign = 'JA1FIDZ'",
                String.class, bookId));
        // 文件里带 MY_GRIDSQUARE 的保留文件值，没带的落台站网格
        assertEquals("OL78TQ", jdbc.queryForObject(
                "SELECT my_grid FROM qso WHERE logbook_id = ? AND callsign = 'JA1FIDX'",
                String.class, bookId));
        assertEquals("OL78TQ", jdbc.queryForObject(
                "SELECT my_grid FROM qso WHERE logbook_id = ? AND callsign = 'JA1FIDZ'",
                String.class, bookId));

        // 导出仍按逐条呼号写回，LoTW 才能按证书分组
        HttpHeaders exportHeaders = new HttpHeaders();
        exportHeaders.setBearerAuth(admin);
        ResponseEntity<String> exported = rest.exchange("/api/logbooks/" + bookId + "/adif/export",
                HttpMethod.GET, new HttpEntity<>(exportHeaders), String.class);
        assertNotNull(exported.getBody());
        assertTrue(exported.getBody().contains("BG2FID/5"),
                "导出的 ADIF 必须保留 /5 操作呼号：" + exported.getBody());
    }

    @Test
    @DisplayName("ADIF 同一通联导入两次：第二次 imported=0，总数不增加")
    void duplicateAdifImportIsSkipped() throws Exception {
        String admin = login();
        String call = "BG2DUP";
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", call), admin).path("code").asInt());

        Map<String, Object> st = new HashMap<>();
        st.put("name", "去重测试台");
        st.put("callsign", call);
        st.put("grid", "OL78VR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, admin);
        assertEquals(200, station.path("code").asInt(), station.toString());
        long stationId = station.path("data").path("id").asLong();

        long bookId = -1;
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, admin).path("data")) {
            if (call.equals(n.path("callsign").asText())) {
                bookId = n.path("id").asLong();
            }
        }
        assertTrue(bookId > 0);

        String adif = "ADIF 3.1.4\n<EOH>\n"
                + "<CALL:7>JA1DUPX<QSO_DATE:8>20261201<TIME_ON:6>080000<BAND:3>20m<MODE:3>FT8"
                + "<RST_SENT:3>-10<RST_RCVD:3>-12<EOR>\n";

        assertEquals(1, importAdif(bookId, stationId, adif, admin).path("imported").asInt());
        JsonNode second = importAdif(bookId, stationId, adif, admin);
        assertEquals(0, second.path("imported").asInt(), second.toString());
        assertEquals(1, second.path("duplicated").asInt(), second.toString());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM qso WHERE logbook_id = ? AND deleted = 0", Integer.class, bookId));
    }

    private JsonNode importAdif(long bookId, long stationId, String adif, String token) throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(adif.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "dup.adi";
            }
        });
        form.add("stationId", String.valueOf(stationId));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + bookId
                        + "/adif/import?skipDuplicates=false",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        JsonNode body = json.readTree(res.getBody());
        assertEquals(200, body.path("code").asInt(), body.toString());
        return body.path("data");
    }

    // ---------------- helpers ----------------

    private String login() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", "admin");
        body.put("password", "admin123");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("accessToken").asText();
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}