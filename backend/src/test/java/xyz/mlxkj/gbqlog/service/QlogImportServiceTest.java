package xyz.mlxkj.gbqlog.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.mlxkj.gbqlog.common.BizException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.util.AdifParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * QLog 库 → ADIF 文本的翻译层。
 *
 * <p>只测这一段：真正入库仍走 {@link AdifService#importAdif}，那条路径已有
 * {@code QsoFlowIntegrationTest} 覆盖。
 * 这里要锁的是三件容易出错的事：时间必须换算成 UTC、REAL 列不能带浮点尾巴、
 * 非 SQLite 文件要给出能照做的提示。</p>
 */
class QlogImportServiceTest {

    @TempDir
    Path tempDir;

    private QlogImportService service() {
        AdifService adif = mock(AdifService.class);
        when(adif.adifHeader()).thenReturn("GBQlog test header\n<EOH>\n");
        return new QlogImportService(adif);
    }

    /** 造一个迷你 qlog.db：只建导入会用到的列。 */
    private Path fakeQlogDb(Path dir, String insertSql) throws Exception {
        Path db = dir.resolve("qlog.db");
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + db.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE contacts (
                        id INTEGER PRIMARY KEY,
                        start_time TEXT, end_time TEXT, callsign TEXT,
                        rst_sent TEXT, rst_rcvd TEXT, freq REAL, freq_rx REAL,
                        band TEXT, mode TEXT, submode TEXT, tx_pwr REAL,
                        gridsquare TEXT, dxcc INTEGER, country TEXT, cont TEXT,
                        cqz INTEGER, ituz INTEGER, pfx TEXT, state TEXT,
                        qsl_sent TEXT, qsl_rcvd TEXT, qsl_sdate TEXT, qsl_rdate TEXT,
                        lotw_qsl_sent TEXT, lotw_qsl_rcvd TEXT,
                        comment TEXT, notes TEXT, operator TEXT, station_callsign TEXT,
                        my_rig TEXT, my_gridsquare TEXT, my_cq_zone INTEGER
                    )""");
            st.execute(insertSql);
        }
        return db;
    }

    @Test
    @DisplayName("contacts → ADIF：时间换算 UTC、波段与功率原样、操作者保留")
    void convertsContactsToAdif() throws Exception {
        Path db = fakeQlogDb(tempDir, """
                INSERT INTO contacts (id, start_time, end_time, callsign, rst_sent, rst_rcvd,
                    freq, band, mode, tx_pwr, gridsquare, dxcc, country, cont, cqz, ituz, pfx,
                    operator, station_callsign, my_rig)
                VALUES (1, '2023-12-28T22:20:00.000+08:00', '2023-12-28T22:21:30.000+08:00',
                    'bg9pky', '59', '59', 145.97, '2m', 'FM', 5.0, 'OL78WR', 318, 'China', 'AS',
                    24, 44, 'BG9', 'BG2ABC/5', 'BG2ABC/5', 'g90S')""");

        List<Map<String, Object>> rows = service().readContacts(db);
        assertEquals(1, rows.size());

        List<Map<String, String>> records = AdifParser.parse(service().toAdif(rows));
        assertEquals(1, records.size());
        Map<String, String> r = records.get(0);
        assertEquals("BG9PKY", r.get("CALL"), "呼号统一大写");
        assertEquals("20231228", r.get("QSO_DATE"));
        assertEquals("142000", r.get("TIME_ON"), "+08:00 必须换算成 UTC");
        assertEquals("142130", r.get("TIME_OFF"));
        assertEquals("2m", r.get("BAND"));
        assertEquals("FM", r.get("MODE"));
        assertEquals("145.97", r.get("FREQ"));
        assertEquals("5", r.get("TX_PWR"), "REAL 不能带 .0 尾巴");
        assertEquals("BG2ABC/5", r.get("OPERATOR"), "本台呼号要保留，不能被台站覆盖");
        assertEquals("BG2ABC/5", r.get("STATION_CALLSIGN"));
        assertEquals("g90S", r.get("MY_RIG"));
    }

    @Test
    @DisplayName("中国台站不写 STATE：交给省份判定填中文省名")
    void skipStateForChina() throws Exception {
        Path db = fakeQlogDb(tempDir, """
                INSERT INTO contacts (id, start_time, callsign, band, mode, country, state)
                VALUES (1, '2024-01-01 03:00:00', 'BG5BTK', '20m', 'FT8', 'China', 'JX')""");
        List<Map<String, String>> records = AdifParser.parse(service().toAdif(service().readContacts(db)));
        assertEquals(null, records.get(0).get("STATE"), "中国实体不应带 ADIF 行政区代码");
    }

    @Test
    @DisplayName("传错文件：明确说是 SQLite 库不对，并给出 QLog 库的正确路径")
    void rejectsNonSqlite() throws Exception {
        MultipartFile wrong = new MockMultipartFile("file", "qlog.db", "application/octet-stream",
                "<call:5>BG5IOW <EOR>".getBytes(StandardCharsets.UTF_8));
        QlogImportService s = service();
        BizException e = assertThrows(BizException.class, () -> s.importDb(wrong, 1L, true, null));
        assertTrue(e.getMessage().contains("SQLite"), e.getMessage());
        assertTrue(e.getMessage().contains("LOCALAPPDATA"), "应告诉用户 qlog.db 在哪：" + e.getMessage());

        BizException none = assertThrows(BizException.class, () -> s.importDb(null, 1L, true, null));
        assertTrue(none.getMessage().contains("请选择"), none.getMessage());
    }

    @Test
    @DisplayName("不是 QLog 的库（没有 contacts 表）：提示指向「选错文件」")
    void rejectsDbWithoutContacts() throws Exception {
        Path db = tempDir.resolve("other.db");
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + db.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE settings (k TEXT, v TEXT)");
        }
        BizException e = assertThrows(BizException.class, () -> service().readContacts(db));
        assertTrue(e.getMessage().contains("contacts"), e.getMessage());
    }
}
