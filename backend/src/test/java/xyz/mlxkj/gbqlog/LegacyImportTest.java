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
 * 老版本 hamlogbook 的 mysqldump 整库导入。
 *
 * <p>用一份最小但结构完整的老库脚本覆盖：台站/日志簿、通联（含频率预设名与卫星名）、
 * 确认、寄出卡 + 图片、卡片往来账、设备、频率预设、通信地址。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqloglegacy;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.legacy-import.enforce-guard=false",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class LegacyImportTest {

    private static final String ADMIN_CALL = "BG2LEG";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("老库 mysqldump：台站/通联/确认/卡片/往来账/地址逐项落库")
    void importsOldDump() throws Exception {
        String token = login();
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", ADMIN_CALL), token).path("code").asInt());

        String dump = oldDump();
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(dump.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "logbook.sql";
            }
        });
        form.add("callsign", ADMIN_CALL);
        form.add("suffixStations", "1");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange("/api/setup/import-legacy", HttpMethod.POST,
                new HttpEntity<>(form, headers), String.class);
        JsonNode body = json.readTree(res.getBody());
        assertEquals(200, body.path("code").asInt(), body.toString());
        assertEquals(2, body.path("data").path("qsoCount").asInt(), body.toString());
        assertEquals(2, body.path("data").path("stations").asInt());

        // 台站：老 id=1 记成 /5，id=2 记成本体
        assertEquals(ADMIN_CALL + "/5", jdbc.queryForObject(
                "SELECT callsign FROM station WHERE name = '测试台站'", String.class));
        assertEquals(ADMIN_CALL, jdbc.queryForObject(
                "SELECT callsign FROM station WHERE name = '二号台'", String.class));

        // 通联：时间 −8h、卫星名、频率预设、QSL 编码
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM qso WHERE deleted = FALSE", Integer.class));
        assertEquals(java.time.LocalDateTime.of(2026, 11, 30, 12, 0), jdbc.queryForObject(
                "SELECT qso_time_utc FROM qso WHERE callsign = 'JA1ABC'",
                java.time.LocalDateTime.class));
        assertEquals("2m", jdbc.queryForObject(
                "SELECT band FROM qso WHERE callsign = 'VR2XYZ'", String.class));
        assertEquals("SO-50", jdbc.queryForObject(
                "SELECT sat_name FROM qso WHERE callsign = 'VR2XYZ'", String.class));
        assertEquals("Y", jdbc.queryForObject(
                "SELECT qsl_sent FROM qso WHERE callsign = 'JA1ABC'", String.class));
        assertEquals("Y", jdbc.queryForObject(
                "SELECT qsl_rcvd FROM qso WHERE callsign = 'JA1ABC'", String.class));

        // 确认记录
        assertNotNull(jdbc.queryForObject(
                "SELECT confirmed_at FROM qso WHERE callsign = 'JA1ABC'", java.sql.Timestamp.class));

        // 寄出卡 + 图片 + 签收状态
        Map<String, Object> card = jdbc.queryForMap(
                "SELECT status, image_url, note FROM qsl_card WHERE contact_callsign = 'JA1ABC'");
        assertEquals("SIGNED", card.get("status"));
        assertEquals("https://example.com/card.png", card.get("image_url"));
        assertTrue(String.valueOf(card.get("note")).contains("已签收"));

        // 往来账 / 设备 / 频率预设 / 地址
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM card_exchange", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM device", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM frequency_preset", Integer.class));
        assertEquals("张三", jdbc.queryForObject("SELECT name FROM user_address", String.class));

        // 重复导入仍可执行（先清空再重建），不会出现主键冲突
        ResponseEntity<String> again = rest.exchange("/api/setup/import-legacy", HttpMethod.POST,
                new HttpEntity<>(form, new HttpHeaders() {{
                    setContentType(MediaType.MULTIPART_FORM_DATA);
                    setBearerAuth(token);
                }}), String.class);
        assertEquals(200, json.readTree(again.getBody()).path("code").asInt(),
                json.readTree(again.getBody()).toString());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM qso WHERE deleted = FALSE", Integer.class));
    }

    /** 最小老库脚本：表结构只需让检测认出来，导入器只读 INSERT。 */
    private String oldDump() {
        return """
                -- MySQL dump (old hamlogbook)
                CREATE TABLE `log` (
                  `id` int NOT NULL,
                  PRIMARY KEY (`id`)
                );
                CREATE TABLE `station` (`stationid` int NOT NULL);
                INSERT INTO `station` VALUES (1,'测试台站','OL78vr','28.700000, 115.800000','一号台备注')
                ,(2,'二号台','PM95aa','35.000000, 139.000000','二号台备注');
                INSERT INTO `log` VALUES (1,'JA1ABC','14.074','FT8','00001','DP','2026-11-30 20:00:00','-10','-12','100W','50W','N/A','PM95','139.000000, 35.000000','3','2','备注一',1)
                ,(2,'VR2XYZ','SO-50','FM','00001','YAGI','2026-11-30 21:00:00','59','59','5W','5','N/A','OL78','28.700000, 115.800000','NULL','NULL','NULL',2);
                INSERT INTO `device` VALUES ('00001','测试电台','SN123');
                INSERT INTO `freq` VALUES ('14.074','14.074','14.074','FT8','');
                INSERT INTO `confirm` VALUES (1,'2026-11-30 22:00:00','1');
                INSERT INTO `mail` VALUES (1,'中国邮政平信','CN123','2026-11-30 22:10:00 已发出\\n2026-12-01 08:00:00 已签收','Q001');
                INSERT INTO `qsl` VALUES ('Q001','https://example.com/card.png');
                INSERT INTO `card` VALUES ('JA1ABC','1','1','2026-12-01 09:00:00',2);
                INSERT INTO `addr` VALUES (1,'测试地址','13800000000','张三','150000');
                """;
    }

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