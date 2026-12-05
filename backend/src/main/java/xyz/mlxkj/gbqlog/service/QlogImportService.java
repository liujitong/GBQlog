package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.ChinaProvinces;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * QLog 桌面版（qlog.db）导入。
 *
 * <p><b>为什么不用现成的 ADIF 导入</b>：QLog 的日志就是 SQLite 库，
 * 库里的 {@code contacts} 表字段名基本是 ADIF 标签的小写形式，但值做过类型化
 * （时间是带时区的 ISO 字符串、频率是 REAL、布尔是 Y/N），直接照着写一套入库逻辑
 * 等于把 {@link AdifService} 里那套去重、DXCC 补全、台站归属逻辑复制一遍。
 * 这里只做「SQLite 行 → ADIF 文本」的翻译，随后交给同一条导入通道，
 * 保证 QLog 导入与 ADIF 导入的结果、计数口径、失败提示完全一致。</p>
 *
 * <p>只读：把上传的文件落到临时目录，用 sqlite-jdbc 以只读方式打开，读完即删，
 * 不碰用户 QLog 的安装目录。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QlogImportService {

    /** SQLite 文件头，用来区分「传错了文件」与「库结构不对」。 */
    private static final byte[] SQLITE_MAGIC = "SQLite format 3\u0000".getBytes(StandardCharsets.US_ASCII);

    /** 一次导入的上限，防止误传几十万条把事务撑爆。 */
    private static final int MAX_ROWS = 200_000;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    private final AdifService adifService;

    /**
     * 导入 QLog 的 qlog.db。
     *
     * @param file           上传的 SQLite 文件
     * @param logbookId      目标日志簿
     * @param skipDuplicates 是否跳过重复（呼号 + 波段 + 模式 + 时间）
     * @param user           操作者
     * @return 与 ADIF 导入同结构的导入结果
     */
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public QsoDtos.ImportResult importDb(MultipartFile file, Long logbookId, boolean skipDuplicates, AuthUser user)
            throws Exception {
        return importDb(file, logbookId, skipDuplicates, user, null);
    }

    /**
     * 按指定默认值导入。
     *
     * <p>整个「读 SQLite → 转 ADIF → 入库」放在一个事务里（含内层
     * {@link AdifService#importAdif} 的写入），中途异常不会留下半截数据。</p>
     *
     * @param defaults 台站/设备/本台呼号等默认值；文件里已有的值不会被覆盖
     */
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public QsoDtos.ImportResult importDb(MultipartFile file, Long logbookId, boolean skipDuplicates,
                                         AuthUser user, QsoDtos.ImportOptions defaults) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择 QLog 的 qlog.db 文件");
        }
        Path temp = Files.createTempFile("gbqlog-qlog-", ".db");
        try {
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            assertSqlite(temp);
            List<Map<String, Object>> rows = readContacts(temp);
            if (rows.isEmpty()) {
                throw new BizException(400, "这个 qlog.db 里没有通联记录（contacts 表为空）");
            }
            String adif = toAdif(rows);
            QsoDtos.ImportResult result = adifService.importAdif(adif, logbookId, skipDuplicates, user, defaults);
            List<String> messages = new ArrayList<>(result.messages());
            messages.add(0, "已从 qlog.db 读取 " + rows.size() + " 条通联");
            return new QsoDtos.ImportResult(result.imported(), result.duplicated(), result.failed(),
                    result.total(), messages, result.preview());
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (Exception e) {
                log.debug("临时文件清理失败：{}", e.getMessage());
            }
        }
    }

    /** 文件头校验：不是 SQLite 就直说，别让操作者对着「导入失败」猜。 */
    private void assertSqlite(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(SQLITE_MAGIC.length);
            if (head.length < SQLITE_MAGIC.length) {
                throw new BizException(400, "文件太小，不像是 QLog 的 qlog.db");
            }
            for (int i = 0; i < SQLITE_MAGIC.length; i++) {
                if (head[i] != SQLITE_MAGIC[i]) {
                    throw new BizException(400,
                            "这不是 QLog 的数据库文件（qlog.db 是 SQLite 格式）。"
                                    + "如果是 .adi / .adif 备份，请用「导入 ADIF」；"
                                    + "QLog 的库默认在 %LOCALAPPDATA%\\hamradio\\QLog\\qlog.db。");
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "读取上传文件失败：" + e.getMessage());
        }
    }

    /**
     * 读出 {@code contacts} 的全部行。
     *
     * <p>列名统一转小写（QLog 各版本建表语句的大小写写法不完全一致），
     * 值原样保留 {@code Object}，由 {@link #toAdif} 统一做字符串化与时间换算。</p>
     */
    List<Map<String, Object>> readContacts(Path db) {
        // 传的是临时副本，直接用可写连接即可；sqlite-jdbc 的 url 用正斜杠更稳
        String url = "jdbc:sqlite:" + db.toAbsolutePath().toString().replace('\\', '/');
        try (Connection conn = DriverManager.getConnection(url);
             Statement st = conn.createStatement()) {
            st.setMaxRows(MAX_ROWS);
            List<Map<String, Object>> rows = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SELECT * FROM contacts ORDER BY start_time, id")) {
                ResultSetMetaData meta = rs.getMetaData();
                int n = meta.getColumnCount();
                String[] names = new String[n];
                for (int i = 1; i <= n; i++) {
                    names[i - 1] = meta.getColumnLabel(i).toLowerCase(Locale.ROOT);
                }
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= n; i++) {
                        Object v = rs.getObject(i);
                        if (v != null) {
                            row.put(names[i - 1], v);
                        }
                    }
                    rows.add(row);
                }
            }
            return rows;
        } catch (SQLException e) {
            throw new BizException(400, "读取 qlog.db 失败："
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                    + "。请确认选的是 QLog 的日志库（含 contacts 表），而不是它的配置库。");
        }
    }

    /** 把 SQLite 行翻成 ADIF 文本（含表头）。 */
    String toAdif(List<Map<String, Object>> rows) {
        StringBuilder sb = new StringBuilder(adifService.adifHeader());
        for (Map<String, Object> row : rows) {
            appendRecord(sb, row);
        }
        return sb.toString();
    }

    private void appendRecord(StringBuilder sb, Map<String, Object> row) {
        String call = text(row.get("callsign"));
        if (call == null) {
            return;
        }
        append(sb, "CALL", call.toUpperCase(Locale.ROOT));

        String[] on = utcStamp(row.get("start_time"));
        if (on == null) {
            // 没有开始时间的行 ADIF 侧也会被丢弃，这里提前跳过，避免产生"失败"噪声
            return;
        }
        append(sb, "QSO_DATE", on[0]);
        append(sb, "TIME_ON", on[1]);
        String[] off = utcStamp(row.get("end_time"));
        if (off != null && !(off[0].equals(on[0]) && off[1].equals(on[1]))) {
            append(sb, "QSO_DATE_OFF", off[0]);
            append(sb, "TIME_OFF", off[1]);
        }

        append(sb, "BAND", text(row.get("band")));
        append(sb, "MODE", text(row.get("mode")));
        append(sb, "SUBMODE", text(row.get("submode")));
        append(sb, "FREQ", number(row.get("freq")));
        append(sb, "FREQ_RX", number(row.get("freq_rx")));
        append(sb, "RST_SENT", text(row.get("rst_sent")));
        append(sb, "RST_RCVD", text(row.get("rst_rcvd")));
        append(sb, "TX_PWR", number(row.get("tx_pwr")));
        append(sb, "RX_PWR", number(row.get("rx_pwr")));

        String country = text(row.get("country"));
        append(sb, "COUNTRY", country);
        append(sb, "DXCC", number(row.get("dxcc")));
        append(sb, "CONT", text(row.get("cont")));
        append(sb, "CQZ", number(row.get("cqz")));
        append(sb, "ITUZ", number(row.get("ituz")));
        append(sb, "PFX", text(row.get("pfx")));
        append(sb, "GRIDSQUARE", text(row.get("gridsquare")));
        append(sb, "CNTY", text(row.get("cnty")));
        append(sb, "IOTA", text(row.get("iota")));
        append(sb, "SOTA_REF", text(row.get("sota_ref")));
        append(sb, "POTA_REF", text(row.get("pota_ref")));
        append(sb, "WWFF_REF", text(row.get("wwff_ref")));
        // STATE：中国相关实体留空，交给 ChinaProvinces 按呼号判中文省名；
        // QLog 存的是 ADIF 的二级行政区代码（JX / FJ），直接写进来会与本站口径打架
        if (country == null || !ChinaProvinces.isChinaFamily(country)) {
            append(sb, "STATE", text(row.get("state")));
        }

        append(sb, "QSL_SENT", yesNo(row.get("qsl_sent")));
        append(sb, "QSL_RCVD", yesNo(row.get("qsl_rcvd")));
        append(sb, "QSL_SENT_VIA", text(row.get("qsl_sent_via")));
        append(sb, "QSL_RCVD_VIA", text(row.get("qsl_rcvd_via")));
        append(sb, "QSLSDATE", date(row.get("qsl_sdate")));
        append(sb, "QSLRDATE", date(row.get("qsl_rdate")));
        append(sb, "LOTW_QSL_SENT", yesNo(row.get("lotw_qsl_sent")));
        append(sb, "LOTW_QSL_RCVD", yesNo(row.get("lotw_qsl_rcvd")));
        append(sb, "EQSL_QSL_SENT", yesNo(row.get("eqsl_qsl_sent")));
        append(sb, "EQSL_QSL_RCVD", yesNo(row.get("eqsl_qsl_rcvd")));

        append(sb, "NAME", text(row.get("name")));
        append(sb, "QTH", text(row.get("qth")));
        append(sb, "EMAIL", text(row.get("email")));
        append(sb, "QSL_VIA", text(row.get("qsl_via")));
        append(sb, "COMMENT", text(row.get("comment")));
        append(sb, "NOTES", text(row.get("notes")));
        append(sb, "QSLMSG", text(row.get("qslmsg")));
        append(sb, "CONTEST_ID", text(row.get("contest_id")));
        append(sb, "SRX", text(row.get("srx")));
        append(sb, "STX", text(row.get("stx")));
        append(sb, "PROP_MODE", text(row.get("prop_mode")));
        append(sb, "SAT_NAME", xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(text(row.get("sat_name"))));
        append(sb, "SAT_MODE", text(row.get("sat_mode")));

        // 本台信息：MY_RIG 是 ADIF 规定的"本台设备"，QLog 的 rig 是对方/本次用的电台
        append(sb, "MY_RIG", text(row.get("my_rig")));
        append(sb, "MY_ANTENNA", text(row.get("my_antenna")));
        append(sb, "MY_GRIDSQUARE", text(row.get("my_gridsquare")));
        append(sb, "MY_CQ_ZONE", number(row.get("my_cq_zone")));
        append(sb, "MY_ITU_ZONE", number(row.get("my_itu_zone")));

        // 操作者：QLog 的 operator 就是当次使用的本台呼号（如 N0CALL/5），
        // 与本站「一台站可有多操作呼号」的模型正好对应
        append(sb, "OPERATOR", text(row.get("operator")));
        append(sb, "STATION_CALLSIGN", text(row.get("station_callsign")));

        sb.append("<EOR>\n");
    }

    /** {@code <TAG:字节长度>值 }，与 {@link AdifService} 的写法保持一致。 */
    private void append(StringBuilder sb, String tag, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        sb.append('<').append(tag).append(':')
                .append(value.getBytes(StandardCharsets.UTF_8).length)
                .append('>').append(value).append(' ');
    }

    private String text(Object v) {
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    /** REAL / INTEGER 列转字符串，避免 7.074000000000001 这种浮点尾巴。 */
    private String number(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.rint(d)) {
                return String.valueOf((long) d);
            }
            return String.valueOf(d);
        }
        return text(v);
    }

    private String yesNo(Object v) {
        String s = text(v);
        if (s == null) {
            return null;
        }
        String u = s.toUpperCase(Locale.ROOT);
        return switch (u) {
            case "Y", "YES", "TRUE", "1" -> "Y";
            case "N", "NO", "FALSE", "0" -> "N";
            default -> null;
        };
    }

    /** {@code 2024-01-04} / {@code 20240104} → {@code 20240104}。 */
    private String date(Object v) {
        String s = text(v);
        if (s == null) {
            return null;
        }
        String digits = s.replaceAll("[^0-9]", "");
        return digits.length() >= 8 ? digits.substring(0, 8) : null;
    }

    /**
     * QLog 的时间列 → ADIF 的 {@code [yyyyMMdd, HHmmss]}（UTC）。
     *
     * <p>QLog 存的是带偏移的 ISO 串（{@code 2023-12-28T14:20:00.000+00:00}），
     * 早期版本可能是 {@code 2023-12-28 14:20:00} 这样的裸时间（本身即 UTC）。
     * 两种都要认，且带偏移的统一换算到 UTC —— 本站所有时间都以 UTC 入库。</p>
     */
    private String[] utcStamp(Object v) {
        String s = text(v);
        if (s == null) {
            return null;
        }
        LocalDateTime utc;
        try {
            if (s.endsWith("Z") || s.matches(".*[+-]\\d{2}:?\\d{2}$")) {
                utc = OffsetDateTime.parse(s.replace(' ', 'T')).withOffsetSameInstant(ZoneOffset.UTC)
                        .toLocalDateTime();
            } else {
                String t = s.replace(' ', 'T');
                if (t.length() >= 19) {
                    t = t.substring(0, 19);
                }
                utc = LocalDateTime.parse(t);
            }
        } catch (Exception e) {
            return null;
        }
        return new String[]{DATE.format(utc), TIME.format(utc)};
    }
}
