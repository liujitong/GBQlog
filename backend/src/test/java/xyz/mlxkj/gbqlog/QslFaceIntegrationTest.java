package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import xyz.mlxkj.gbqlog.service.MailService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/** QSL 卡面统一：实体卡必填、电子卡模板背景、巡检/补图、遗留外链迁移、未发卡 QSO 过滤。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogqslface;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.upload-dir=target/test-uploads-qslface",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class QslFaceIntegrationTest {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;
    @MockBean
    private MailService mailService;

    private final ObjectMapper json = new ObjectMapper();
    private static final String IMG_NAME = "cccccccccccccccccccccccccccccccc.png";
    private static final String IMG_URL = "/api/public/qsl-image/" + IMG_NAME;

    @Test
    @DisplayName("卡面统一与巡检修复")
    void cardFaceRulesAndInspection() throws Exception {
        String token = login();
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2FACE"), token).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/stations", Map.of(
                "name", "卡面测试台", "callsign", "BG2FACE", "grid", "OL78VR"), token).path("code").asInt());
        long logbookId = jdbc.queryForObject("SELECT id FROM logbook WHERE callsign='BG2FACE'", Long.class);
        Path dir = Path.of("target", "test-uploads-qslface", "qsl");
        Files.createDirectories(dir);
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20};
        Files.write(dir.resolve(IMG_NAME), png);
        JsonNode createdImg = call(HttpMethod.POST, "/api/qsl-images", Map.of(
                "name", "测试实体卡面", "imageUrl", IMG_URL), token);
        assertEquals(200, createdImg.path("code").asInt(), createdImg.toString());
        String faceCode = createdImg.path("data").path("code").asText();
        assertTrue(faceCode.startsWith("IMG"), "编号应由系统自动生成: " + faceCode);
        assertEquals("测试实体卡面", createdImg.path("data").path("name").asText());
        // 编辑只改自定义名称，系统编号不可修改
        JsonNode renamed = call(HttpMethod.PUT, "/api/qsl-images/" + createdImg.path("data").path("id").asLong(),
                Map.of("code", "HACKED", "name", "改名为秋季通联卡", "imageUrl", IMG_URL), token);
        assertEquals(200, renamed.path("code").asInt(), renamed.toString());
        assertEquals(faceCode, renamed.path("data").path("code").asText(), "系统编号不可编辑");
        assertEquals("改名为秋季通联卡", renamed.path("data").path("name").asText());

        // 1) 实体卡不选卡面 → 400
        Map<String, Object> noFace = new HashMap<>();
        noFace.put("logbookId", logbookId);
        noFace.put("direction", "OUT");
        noFace.put("status", "PENDING");
        noFace.put("contactCallsign", "JA1FACE");
        noFace.put("qslVia", "B");
        noFace.put("cardType", "PHYSICAL");
        JsonNode reject = call(HttpMethod.POST, "/api/qsl", noFace, token);
        assertEquals(400, reject.path("code").asInt(), reject.toString());
        assertTrue(reject.path("message").asText().contains("实体卡"), reject.toString());

        // 2) 实体卡选择图片库卡面 → 成功
        noFace.put("imageCode", faceCode);
        JsonNode physical = call(HttpMethod.POST, "/api/qsl", noFace, token);
        assertEquals(200, physical.path("code").asInt(), physical.toString());
        assertEquals(faceCode, physical.path("data").path("imageCode").asText());
        assertEquals(IMG_URL, physical.path("data").path("imageUrl").asText());
        assertEquals("OK", physical.path("data").path("faceState").asText());

        // 3) 电子卡：模板没有背景图 → 400 明确提示
        JsonNode tplEmpty = call(HttpMethod.POST, "/api/qsl-email/templates", Map.of(
                "name", "无背景模板", "backgroundUrl", "", "configJson", "{}"), token);
        assertEquals(200, tplEmpty.path("code").asInt(), tplEmpty.toString());
        Map<String, Object> eBody = new HashMap<>();
        eBody.put("logbookId", logbookId);
        eBody.put("direction", "OUT");
        eBody.put("status", "PENDING");
        eBody.put("contactCallsign", "JA1FACE");
        eBody.put("qslVia", "E");
        eBody.put("cardType", "ELECTRONIC");
        eBody.put("eqslTemplateId", tplEmpty.path("data").path("id").asLong());
        JsonNode emptyTplReject = call(HttpMethod.POST, "/api/qsl", eBody, token);
        assertEquals(400, emptyTplReject.path("code").asInt(), emptyTplReject.toString());
        assertTrue(emptyTplReject.path("message").asText().contains("背景"), emptyTplReject.toString());

        // 4) 正常模板 → 电子卡自动带 backgroundUrl，imageCode 保持 NULL
        JsonNode tpl = call(HttpMethod.POST, "/api/qsl-email/templates", Map.of(
                "name", "正常模板", "backgroundUrl", IMG_URL, "configJson", "{}"), token);
        assertEquals(200, tpl.path("code").asInt(), tpl.toString());
        long tplId = tpl.path("data").path("id").asLong();
        eBody.put("eqslTemplateId", tplId);
        JsonNode electronic = call(HttpMethod.POST, "/api/qsl", eBody, token);
        assertEquals(200, electronic.path("code").asInt(), electronic.toString());
        assertTrue(electronic.path("data").path("imageCode").isNull()
                        || electronic.path("data").path("imageCode").isMissingNode(),
                "电子卡 image_code 必须为 NULL: " + electronic.path("data"));
        assertEquals(IMG_URL, electronic.path("data").path("imageUrl").asText());
        assertEquals(tplId, electronic.path("data").path("eqslTemplateId").asLong());
        assertEquals("ELECTRONIC", electronic.path("data").path("faceKind").asText());
        assertEquals("OK", electronic.path("data").path("faceState").asText());

        // 5) 发送电子 QSL：成功写卡 image_url=模板背景、image_code=NULL，列表显示电子卡
        Map<String, Object> qsoBody = new HashMap<>();
        qsoBody.put("logbookId", logbookId);
        qsoBody.put("stationId", jdbc.queryForObject("SELECT id FROM station WHERE base_callsign='BG2FACE'", Long.class));
        qsoBody.put("callsign", "JA1EQSL");
        qsoBody.put("mode", "FT8");
        qsoBody.put("qsoTimeUtc", "2026-12-23T04:00:00");
        qsoBody.put("band", "20m");
        qsoBody.put("freqMhz", 14.074);
        qsoBody.put("rstSent", "-08");
        qsoBody.put("rstRecv", "-13");
        qsoBody.put("txPower", 50);
        qsoBody.put("grid", "PM95");
        JsonNode qso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qsoBody, token);
        assertEquals(200, qso.path("code").asInt(), qso.toString());
        long qsoId = qso.path("data").path("id").asLong();
        String b64 = Base64.getEncoder().encodeToString(png);
        JsonNode sent = call(HttpMethod.POST, "/api/qsl-email/send", Map.of(
                "qsoId", String.valueOf(qsoId), "to", "ja1eqsl@example.com",
                "templateId", String.valueOf(tplId), "lang", "zh",
                "imageBase64", "data:image/png;base64," + b64), token);
        assertEquals(200, sent.path("code").asInt(), sent.toString());
        long cardId = sent.path("data").path("cardId").asLong();
        Map<String, Object> dbCard = jdbc.queryForMap("SELECT image_code,image_url,eqsl_template_id FROM qsl_card WHERE id=?", cardId);
        assertTrue(dbCard.get("image_code") == null, "电子卡 image_code 应为 NULL: " + dbCard);
        assertEquals(IMG_URL, dbCard.get("image_url"));
        assertEquals(tplId, ((Number) dbCard.get("eqsl_template_id")).longValue());

        // 电子 QSL 卡片改为附件随信发送：正文不再内嵌卡片图/引用 cid，模板明确提示附件信息
        ArgumentCaptor<String> htmlCap = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<byte[]> attachCap = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<String> nameCap = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> mimeCap = ArgumentCaptor.forClass(String.class);
        verify(mailService).sendHtmlWithAttachment(eq("ja1eqsl@example.com"), anyString(),
                htmlCap.capture(), attachCap.capture(), nameCap.capture(), mimeCap.capture());
        String mailHtml = htmlCap.getValue();
        String qslNo = sent.path("data").path("qslNo").asText();
        assertFalse(mailHtml.contains("<img"), "邮件正文不应再内嵌 QSL 卡片图: " + mailHtml);
        assertFalse(mailHtml.contains("cid:qslcard"), "邮件正文不应再引用 cid 内嵌图: " + mailHtml);
        assertTrue(mailHtml.contains("附件"), "新版模板应说明卡片在附件中: " + mailHtml);
        assertTrue(mailHtml.contains("QSL_" + qslNo + "_JA1EQSL.png"), "模板应渲染附件文件名: " + mailHtml);
        assertEquals("QSL_" + qslNo + "_JA1EQSL.png", nameCap.getValue());
        assertEquals("image/png", mimeCap.getValue());
        assertArrayEquals(png, attachCap.getValue(), "附件字节应等于前端渲染的卡片图");
        assertEquals("QSL_" + qslNo + "_JA1EQSL.png", sent.path("data").path("attachment").asText());

        JsonNode page = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qsl?size=50", null, token);
        JsonNode ecard = null;
        for (JsonNode r : page.path("data").path("records")) if (r.path("id").asLong() == cardId) ecard = r;
        assertNotNull(ecard);
        assertEquals("OK", ecard.path("faceState").asText());
        assertEquals("ELECTRONIC", ecard.path("faceKind").asText());
        assertEquals(IMG_URL, ecard.path("imageUrl").asText());
        // 列表带出首条关联 QSO 摘要，供 QSL 收发管理按 QSO 日志风格展示
        assertEquals("卡面测试台", ecard.path("qso").path("stationName").asText());
        assertEquals("-08", ecard.path("qso").path("rstSent").asText());
        assertEquals("-13", ecard.path("qso").path("rstRecv").asText());
        assertEquals("PM95", ecard.path("qso").path("grid").asText());
        assertEquals("20m", ecard.path("qso").path("band").asText());

        // 6) 历史电子卡空卡面 + 历史物理卡失效/空卡面进入巡检
        long uid = jdbc.queryForObject("SELECT id FROM app_user WHERE username='admin'", Long.class);
        jdbc.update("INSERT INTO qsl_image(code,name,image_url,note,created_at,updated_at) VALUES "
                + "('241101','失效卡','https://ham.mlxkj.xyz/pic/241101.png','legacy',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO qsl_card(qsl_no,logbook_id,direction,status,contact_callsign,operator_user_id,image_code,image_url,note,created_at,updated_at) "
                + "VALUES ('BAD-OLD',?,'OUT','SENT','JA1BAD',?,'241101','https://ham.mlxkj.xyz/pic/241101.png','legacy',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", logbookId, uid);
        jdbc.update("INSERT INTO qsl_card(qsl_no,logbook_id,direction,status,contact_callsign,operator_user_id,note,created_at,updated_at) "
                + "VALUES ('MISS-OLD',?,'IN','EXPECTED','JA1MISS',?,'电子 QSL',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", logbookId, uid);
        // V45 中「电子 QSL + 空卡面」会被模板回填；这里验证真实现状能进巡检的两种原因
        JsonNode issues = call(HttpMethod.GET, "/api/qsl/face-issues", null, token);
        assertEquals(200, issues.path("code").asInt(), issues.toString());
        Map<String, JsonNode> issueByNo = new HashMap<>();
        for (JsonNode r : issues.path("data")) issueByNo.put(r.path("qslNo").asText(), r);
        JsonNode bad = issueByNo.get("BAD-OLD");
        assertNotNull(bad, "失效外链应进入巡检: " + issues);
        assertEquals("INVALID", bad.path("faceState").asText());
        assertTrue(bad.path("faceIssue").asText().contains("失效"));
        JsonNode miss = issueByNo.get("MISS-OLD");
        assertNotNull(miss, "空卡面应进入巡检: " + issues);
        assertEquals("MISSING", miss.path("faceState").asText());

        // 7) 巡检逐条修复：失效卡换成有效实体卡面
        long badId = bad.path("id").asLong();
        JsonNode fixed = call(HttpMethod.POST, "/api/qsl/" + badId + "/face",
                Map.of("cardType", "PHYSICAL", "imageCode", faceCode), token);
        assertEquals(200, fixed.path("code").asInt(), fixed.toString());
        assertEquals("OK", fixed.path("data").path("faceState").asText());
        assertEquals(faceCode, fixed.path("data").path("imageCode").asText());

        // 8) 遗留外链本地迁移：有原图 → 改写为本站 URL；无原图保持并标记失效
        Path legacyDir = Path.of("target", "test-uploads-qslface", "pic");
        Files.createDirectories(legacyDir);
        Files.write(legacyDir.resolve("LEGACY1.png"), png);
        jdbc.update("INSERT INTO qsl_card(qsl_no,logbook_id,direction,status,contact_callsign,operator_user_id,image_url,note,created_at,updated_at) "
                + "VALUES ('LEG-OLD',?,'OUT','SENT','JA1LEG',?,'https://ham.mlxkj.xyz/pic/LEGACY1.png','legacy',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", logbookId, uid);
        JsonNode mig = call(HttpMethod.POST, "/api/admin/qsl-face/migrate-legacy", null, token);
        assertEquals(200, mig.path("code").asInt(), mig.toString());
        assertTrue(mig.path("data").path("migrated").asInt() >= 1, mig.toString());
        String migratedUrl = jdbc.queryForObject("SELECT image_url FROM qsl_card WHERE qsl_no='LEG-OLD'", String.class);
        assertTrue(migratedUrl.startsWith("/api/public/qsl-image/"), migratedUrl);

        // 9) 未发送卡片 QSO 过滤（用于关联 QSO 复选框）
        JsonNode qsoPage = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=50&hideCardSent=true", null, token);
        assertEquals(200, qsoPage.path("code").asInt(), qsoPage.toString());
        boolean sentQsoShown = false;
        for (JsonNode r : qsoPage.path("data").path("records")) {
            if (r.path("id").asLong() == qsoId) sentQsoShown = true;
        }
        assertFalse(sentQsoShown, "已发卡 QSO 不应出现在未发卡过滤结果中");
        JsonNode allQso = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=50", null, token);
        assertEquals(1, allQso.path("data").path("total").asInt(), "未过滤时应含该已发卡 QSO");
    }

    @Test
    @DisplayName("旧版内嵌 cid 的电子 QSL 模板自动回退为附件版默认模板")
    void legacyEqslTemplateFallsBackToAttachmentDefault() throws Exception {
        String token = login();
        // 模拟历史保存的自定义 eqsl 正文：带 cid:qslcard 内嵌图，重新发信会产生裂图
        JsonNode saved = call(HttpMethod.PUT, "/api/admin/mail-templates/eqsl", Map.of(
                "lang", "zh", "subject", "[{{siteName}}] 旧电子 QSL",
                "body", "<p>旧模板</p><img src=\"cid:qslcard\" alt=\"QSL\" />"), token);
        assertEquals(200, saved.path("code").asInt(), saved.toString());
        JsonNode preview = call(HttpMethod.GET, "/api/admin/mail-templates/eqsl/preview?lang=zh", null, token);
        assertEquals(200, preview.path("code").asInt(), preview.toString());
        String body = preview.path("data").path("body").asText();
        assertFalse(body.contains("cid:qslcard"), "旧 cid 模板不应继续生效: " + body);
        assertFalse(body.contains("<img"), "回退后的默认模板不应内嵌图片: " + body);
        assertTrue(body.contains("附件：电子 QSL 卡片"), "应回退为新版附件提示模板: " + body);
        assertTrue(body.contains("QSL_DIG-PREVIEW_BG2GBQ.png"), "预览应渲染附件文件名: " + body);
        // 恢复默认，避免影响同上下文其他用例
        call(HttpMethod.POST, "/api/admin/mail-templates/eqsl/reset", Map.of("lang", "zh"), token);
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
