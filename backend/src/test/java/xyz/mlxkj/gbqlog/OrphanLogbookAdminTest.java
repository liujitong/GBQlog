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
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-2 / AC-4 / AC-13：管理端治理孤儿簿，成员绑好之后普通用户能读能导出；
 * 日志簿列表的公开链接必须由后端拼好。
 *
 * <p>孤儿簿 = 交付脚本直接插表造成的形态：{@code logbook_operator} 一行没有、
 * {@code logbook.callsign} 为空、{@code qso_count} 也没人维护。修复前它只有管理员看得见。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogorphan;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                // 2026 的部署形态：对外地址是 8092，不能退回 location.origin
                "gbqlog.public-base-url=http://192.168.242.128:8092/",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class OrphanLogbookAdminTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("管理员可见孤儿簿 → 绑定归属 → 普通用户可读可导出")
    void bindOrphanAndReadAsUser() throws Exception {
        String admin = login("admin", "admin123");
        Account user = register("owneruser");
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2ORP", "userId", user.id()), admin).path("code").asInt());

        // 普通用户自己建一个台站（会有一本正常的簿）；另造一个「交付脚本形态」的台站
        // （直接插表、没有簿），再给它插一本孤儿簿。
        // V19 之后 logbook.station_id 有唯一索引，孤儿簿不能再挤在已有簿的台站上。
        createStation(user.token(), "BG2ORP");
        long normalBook = findLogbook(user.token(), "BG2ORP");
        long legacyStationId = insertLegacyStation(user.id(), "BG2ORP");
        long orphanBook = insertOrphanLogbook(legacyStationId, adminId(), 12);

        // ---- 管理员可见，且以实际行数报 qsoCount ----
        JsonNode orphans = call(HttpMethod.GET, "/api/admin/logbooks/orphans", null, admin);
        assertEquals(200, orphans.path("code").asInt(), orphans.toString());
        JsonNode hit = null;
        for (JsonNode n : orphans.path("data")) {
            if (n.path("id").asLong() == orphanBook) {
                hit = n;
            }
        }
        assertNotNull(hit, "孤儿簿应出现在管理端列表里：" + orphans);
        assertEquals(12, hit.path("qsoCount").asInt(), "应按 qso 实际行数报，而不是没维护的 qso_count");
        assertEquals(0, hit.path("operatorCount").asInt());

        // ---- 非管理员调这个端点 → 403 ----
        assertEquals(403, statusOf(HttpMethod.GET, "/api/admin/logbooks/orphans", null, user.token()));

        // ---- 绑定归属账号 ----
        JsonNode bound = call(HttpMethod.POST, "/api/admin/logbooks/" + orphanBook + "/owner",
                Map.of("userId", user.id()), admin);
        assertEquals(200, bound.path("code").asInt(), bound.toString());
        assertEquals(12, bound.path("data").path("qsoCount").asInt());
        assertEquals(12, jdbc.queryForObject(
                "SELECT qso_count FROM logbook WHERE id = ?", Integer.class, orphanBook),
                "绑定顺带把 qso_count 重算成实际行数");
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM logbook_operator WHERE logbook_id = ? AND user_id = ? AND role = 'SUPER_ADMIN'",
                Integer.class, orphanBook, user.id()));

        // ---- 普通用户用本人令牌读得到、导得出 ----
        JsonNode page = call(HttpMethod.GET, "/api/logbooks/" + orphanBook + "/qso?size=1", null, user.token());
        assertEquals(200, page.path("code").asInt(), page.toString());
        assertEquals(12, page.path("data").path("total").asInt(), "绑定后应能读到全部通联");

        String adif = rawGet("/api/logbooks/" + orphanBook + "/adif/export", user.token());
        assertEquals(12, countOccurrences(adif, "<EOR>"), "导出的条数应与库里一致");

        // ---- AC-13：公开链接由后端按 public-base-url 拼，且带短链 ----
        JsonNode books = call(HttpMethod.GET, "/api/logbooks", null, user.token()).path("data");
        String orphanUrl = null;
        String normalUrl = null;
        for (JsonNode n : books) {
            long id = n.path("id").asLong();
            String url = n.path("publicUrl").asText("");
            if (id == orphanBook) {
                orphanUrl = url;
                assertEquals(1, n.path("operatorCount").asInt(), "operatorCount 应反映成员数");
            }
            if (id == normalBook) {
                normalUrl = url;
                assertEquals(1, n.path("operatorCount").asInt());
            }
        }
        assertNotNull(orphanUrl, "列表必须返回 publicUrl");
        assertTrue(orphanUrl.startsWith("http://192.168.242.128:8092/public/log/"),
                "公开链接要用配置的对外地址拼（末尾斜杠已归一）：" + orphanUrl);
        assertTrue(orphanUrl.contains("/public/log/lb" + orphanBook),
                "老数据没有短链时按 lb<id> 兜底：" + orphanUrl);
        assertNotNull(normalUrl, "正常簿也要返回 publicUrl");
        assertTrue(normalUrl.contains("/public/log/lb" + normalBook), normalUrl);
    }

    // ---------------- helpers ----------------

    private record Account(long id, String token) {
    }

    private long adminId() {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'admin'", Long.class);
    }

    private Account register(String username) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", "UserPass#2026");
        body.put("nickname", username);
        body.put("email", username + "@gbqlog.test");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/register", body, null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        long id = res.path("data").path("user").path("id").asLong();
        // 新注册账号默认访客；测试模拟管理员审批为操作员
        jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", id);
        JsonNode login = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, login.path("code").asInt(), login.toString());
        return new Account(id, login.path("data").path("accessToken").asText());
    }

    private long createStation(String token, String callsign) throws Exception {
        Map<String, Object> st = new HashMap<>();
        st.put("name", callsign + " 台站");
        st.put("callsign", callsign);
        st.put("grid", "OL78VR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        return station.path("data").path("id").asLong();
    }

    /** 直接插表造一个「交付脚本形态」的台站：没有日志簿，只能靠管理端补簿。 */
    private long insertLegacyStation(long ownerUserId, String callsign) {
        jdbc.update("INSERT INTO station (owner_user_id, name, callsign, grid,"
                        + " created_at, updated_at)"
                        + " VALUES (?, ?, ?, 'OL78VR', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                ownerUserId, callsign + " 老台站", callsign);
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM station WHERE owner_user_id = ?",
                Long.class, ownerUserId);
        assertNotNull(id);
        return id;
    }

    private long findLogbook(String token, String callsign) throws Exception {
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, token).path("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                return n.path("id").asLong();
            }
        }
        throw new IllegalStateException("建台站后应有日志簿");
    }

    /**
     * 直接插表造一本「1.8.0 交付脚本形态」的日志簿：callsign 为空、没有成员、qso_count 为 0。
     *
     * @return 新建日志簿的 id
     */
    private long insertOrphanLogbook(long stationId, long createdBy, int qsoCount) {
        jdbc.update("INSERT INTO logbook (station_id, callsign, name, description, visibility, created_by,"
                        + " qso_count, created_at, updated_at)"
                        + " VALUES (?, NULL, ?, ?, 'PRIVATE', ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                stationId, "BG2ORP", "老交付包导入的簿", createdBy);
        Long bookId = jdbc.queryForObject(
                "SELECT MAX(id) FROM logbook WHERE station_id = ?", Long.class, stationId);
        assertNotNull(bookId);
        String stationCallsign = jdbc.queryForObject(
                "SELECT callsign FROM station WHERE id = ?", String.class, stationId);
        for (int i = 0; i < qsoCount; i++) {
            jdbc.update("INSERT INTO qso (logbook_id, station_id, operator_user_id, station_callsign,"
                            + " callsign, band, mode, qso_time_utc, qsl_sent, qsl_rcvd, lotw_sent, lotw_rcvd,"
                            + " eqsl_sent, eqsl_rcvd, deleted, created_at, updated_at)"
                            + " VALUES (?, ?, ?, ?, ?, '20m', 'FT8', ?, 'N', 'N', 'N', 'N', 'N', 'N',"
                            + " FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                    bookId, stationId, createdBy, stationCallsign, "JA1OR" + i,
                    java.sql.Timestamp.valueOf("2026-09-01 00:00:00").toLocalDateTime()
                            .plusHours(i));
        }
        return bookId;
    }

    private int countOccurrences(String text, String needle) {
        int n = 0;
        int idx = text.indexOf(needle);
        while (idx >= 0) {
            n++;
            idx = text.indexOf(needle, idx + needle.length());
        }
        return n;
    }

    private int statusOf(HttpMethod method, String path, Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class)
                .getStatusCode().value();
    }

    private String login(String username, String password) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", password);
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("accessToken").asText();
    }

    private String rawGet(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertEquals(200, res.getStatusCode().value(), "导出应成功");
        return res.getBody();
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