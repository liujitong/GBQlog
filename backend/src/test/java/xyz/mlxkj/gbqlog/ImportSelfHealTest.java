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

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-2 / AC-3：导入必须自己把「簿和成员」兜住，导完数据要看得见、计数要对得上。
 *
 * <p>老形态是：交付脚本直接插表（{@code logbook.callsign} 为空、{@code logbook_operator}
 * 一行没有），导入只往既有的簿里塞 QSO —— 数据在库里，普通用户却一条都看不见。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogimport;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.public-base-url=http://192.168.242.128:8092",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class ImportSelfHealTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("非管理员导入：成员空则按呼号归属补 OWNER，qso_count 与实际行数一致")
    void importHealsOwnerAndCount() throws Exception {
        String admin = login("admin", "admin123");
        Account user = register("importer1");

        // 管理员把呼号配给这个普通用户
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2IMP", "userId", user.id()), admin).path("code").asInt());

        // 普通用户建台站（自动建簿），并把成员行删光 —— 模拟交付脚本造成的孤儿簿
        long logbookId = createStationAndLogbook(user.token(), "BG2IMP", "OL78VR");
        jdbc.update("DELETE FROM logbook_operator WHERE logbook_id = ?", logbookId);
        assertEquals(0, count("SELECT COUNT(*) FROM logbook_operator WHERE logbook_id = ?", logbookId));

        // 导入 40 条：自愈应把 OWNER 补回给呼号归属账号（不是导入者）
        JsonNode res = importAdif(user.token(), logbookId, adif(40, "IMP"));
        assertEquals(200, res.path("code").asInt(), res.toString());
        assertEquals(40, res.path("data").path("imported").asInt(), res.toString());

        assertEquals(1, count("SELECT COUNT(*) FROM logbook_operator WHERE logbook_id = ? AND user_id = ? AND role = 'SUPER_ADMIN'",
                logbookId, user.id()), "成员表为空时应按呼号归属补一个 SUPER_ADMIN");
        assertEquals(40, count("SELECT COUNT(*) FROM qso WHERE logbook_id = ? AND deleted = FALSE", logbookId));
        assertEquals(40, qsoCount(logbookId), "qso_count 必须等于实际行数");

        // 再导 5 条：计数用实际行数重算，不靠累加
        JsonNode more = importAdif(user.token(), logbookId, adif(5, "IMP2"));
        assertEquals(200, more.path("code").asInt(), more.toString());
        assertEquals(45, count("SELECT COUNT(*) FROM qso WHERE logbook_id = ? AND deleted = FALSE", logbookId));
        assertEquals(45, qsoCount(logbookId), "追加导入后 qso_count 仍应与实际行数一致");
    }

    @Test
    @DisplayName("归属账号无效：导入不写任何成员行，也不把导入者当所有者")
    void importNeverFallsBackToImporter() throws Exception {
        String admin = login("admin", "admin123");
        Account user = register("importer2");
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "ZZ9ZZZ", "userId", user.id()), admin).path("code").asInt());
        long logbookId = createStationAndLogbook(user.token(), "ZZ9ZZZ", "PM95");

        // 模拟交付脚本的成品：成员表一行没有，logbook.callsign 也是空的
        jdbc.update("DELETE FROM logbook_operator WHERE logbook_id = ?", logbookId);
        jdbc.update("UPDATE logbook SET callsign = NULL WHERE id = ?", logbookId);
        // 归属账号被停用 → 按「查不到归属」处理
        assertEquals(200, call(HttpMethod.PUT, "/api/admin/users/" + user.id(),
                Map.of("status", "DISABLED"), admin).path("code").asInt());

        JsonNode res = importAdif(admin, logbookId, adif(3, "ORPH"));
        assertEquals(200, res.path("code").asInt(), res.toString());
        assertEquals(3, res.path("data").path("imported").asInt());

        assertEquals("ZZ9ZZZ", jdbc.queryForObject(
                "SELECT callsign FROM logbook WHERE id = ?", String.class, logbookId),
                "导入时要从台站把归属呼号补回来，否则建台站会再建一本空簿");
        assertEquals(0, count("SELECT COUNT(*) FROM logbook_operator WHERE logbook_id = ?", logbookId),
                "呼号查不到有效归属时一条成员都不许写，更不能把导入者（这里是管理员）当所有者");

        // 这类「无成员」的簿必须能被管理端在孤儿列表里找到（此时还没有新台站来补成员）
        boolean listed = false;
        for (JsonNode n : call(HttpMethod.GET, "/api/admin/logbooks/orphans", null, admin).path("data")) {
            if (n.path("id").asLong() == logbookId) {
                listed = true;
                assertEquals(3, n.path("qsoCount").asInt());
            }
        }
        assertTrue(listed, "无成员的簿应出现在孤儿列表里");

        // 1.17 起日志簿按执照呼号一本：同呼号的新台站共用这一本，
        // 建站时会把成员补上（自愈），不会另拆一本
        createStationAndLogbook(admin, "ZZ9ZZZ", "PM95");
        assertEquals(1, count("SELECT COUNT(*) FROM logbook WHERE callsign = ?", "ZZ9ZZZ"),
                "同一执照呼号只应有一本日志簿，新台站挂在同一本下");
        assertEquals(1, count("SELECT COUNT(*) FROM logbook_operator WHERE logbook_id = ?", logbookId),
                "建同一呼号的新台站时应给这本孤儿簿补一个 SUPER_ADMIN");
        assertEquals(3, qsoCount(logbookId), "旧簿的 QSO 不因新建台站而搬走");
    }

@Test
    @DisplayName("导入参数类型不对：HTTP 400 + 可读提示，不再包成「服务器内部错误」")
    void badParameterTypeReturnsReadable400() throws Exception {
        String admin = login("admin", "admin123");
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource("<EOH>\n<CALL:5>BG5BAD<EOR>\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "bad.adi";
            }
        });
        form.add("txPower", "100W");   // 用户在「功率」里多打了单位，BigDecimal 转换必失败
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(admin);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/1/adif/import",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        assertEquals(400, res.getStatusCode().value(), "参数格式错属于调用方问题，必须是 4xx 而不是 500");
        JsonNode body = json.readTree(res.getBody());
        assertEquals(400, body.path("code").asInt());
        String message = body.path("message").asText();
        assertTrue(message.contains("txPower"), "提示要点名是哪个参数：" + message);
        assertTrue(message.contains("100W"), "提示要回显用户填的原值：" + message);
        assertTrue(message.contains("数字"), "提示要说清应该填什么：" + message);
    }

    // ---------------- helpers ----------------

    private record Account(long id, String token) {
    }

    private Account register(String username) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", "UserPass#2026");
        body.put("nickname", username + " 昵称");
        body.put("email", username + "@gbqlog.test");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/register", body, null);
        assertEquals(200, res.path("code").asInt(), "注册应成功：" + res);
        long id = res.path("data").path("user").path("id").asLong();
        // 新注册账号默认访客；测试模拟管理员审批为操作员
        jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", id);
        JsonNode login = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, login.path("code").asInt(), login.toString());
        return new Account(id, login.path("data").path("accessToken").asText());
    }

    /** 建台站并返回自动生成的那本日志簿 id。 */
    private long createStationAndLogbook(String token, String callsign, String grid) throws Exception {
        Map<String, Object> st = new HashMap<>();
        st.put("name", callsign + " 测试台站");
        st.put("callsign", callsign);
        st.put("grid", grid);
        st.put("latitude", 29.208333);
        st.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        JsonNode books = call(HttpMethod.GET, "/api/logbooks", null, token);
        for (JsonNode n : books.path("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                return n.path("id").asLong();
            }
        }
        throw new IllegalStateException("建台站后应有日志簿：" + books);
    }

    /** 生成 count 条互不重复的 ADIF 记录。 */
    private String adif(int count, String tag) {
        StringBuilder sb = new StringBuilder("ADIF 3.1.4\n<EOH>\n\n");
        for (int i = 0; i < count; i++) {
            // 呼号必须 <= 32 且每条唯一：跳过重复判定靠「呼号+波段+模式+时间」
            String call = "BG5" + tag + (char) ('A' + i % 26) + (char) ('A' + i / 26) + "X";
            sb.append("<CALL:").append(call.length()).append('>').append(call).append(' ')
                    .append("<QSO_DATE:8>2026").append(String.format("%02d%02d", 1 + i % 9, 1 + i % 28))
                    .append(" <TIME_ON:6>").append(String.format("%02d%02d00", i % 24, i % 60))
                    .append(" <BAND:3>20m <MODE:3>FT8 <RST_SENT:3>-10 <RST_RCVD:3>-12 <EOR>\n");
        }
        return sb.toString();
    }

    private JsonNode importAdif(String token, long logbookId, String content) throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "self-heal.adi";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + logbookId + "/adif/import",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        return json.readTree(res.getBody());
    }

    private int qsoCount(long logbookId) {
        Integer n = jdbc.queryForObject("SELECT qso_count FROM logbook WHERE id = ?", Integer.class, logbookId);
        return n == null ? 0 : n;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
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