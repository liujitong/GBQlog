package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * QSO 去重：先清理存量重复，再在 MySQL 上加生成列 + 唯一索引。
 *
 * <p>生产 MySQL 用严格唯一约束兜底；H2 测试环境不建该索引（H2 不支持同一套
 * DATE_FORMAT 生成列），由应用层 QsoImportGuard 保证导入不重复。</p>
 */
public class V37__DedupeQsoAndUniqueKey extends BaseJavaMigration {

    private static final String DEDUPE_SQL = """
            SELECT id FROM (
              SELECT id, ROW_NUMBER() OVER (
                PARTITION BY logbook_id, UPPER(callsign), UPPER(COALESCE(band, '')),
                             UPPER(COALESCE(mode, '')), qso_time_utc
                ORDER BY CASE WHEN lotw_rcvd = 'Y' THEN 0 ELSE 1 END,
                         CASE WHEN remark IS NULL OR remark = '日志系统批量导入' THEN 1 ELSE 0 END,
                         id
              ) rn
              FROM qso WHERE deleted = 0
            ) t WHERE rn > 1
            """;

    @Override
    public void migrate(Context ctx) throws Exception {
        Connection conn = ctx.getConnection();
        dedupeActiveRows(conn);
        recomputeCounts(conn);

        String product = conn.getMetaData().getDatabaseProductName().toLowerCase();
        if (product.contains("mysql") || product.contains("mariadb")) {
            addMySqlUniqueKey(conn);
        }
    }

    private void dedupeActiveRows(Connection conn) throws Exception {
        List<Long> ids = new ArrayList<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(DEDUPE_SQL)) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE qso SET deleted = 1 WHERE id = ?")) {
            for (Long id : ids) {
                ps.setLong(1, id);
                ps.addBatch();
            }
            if (!ids.isEmpty()) {
                ps.executeBatch();
            }
        }
    }

    private void recomputeCounts(Connection conn) throws Exception {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    UPDATE logbook SET qso_count = (
                      SELECT COUNT(*) FROM qso q WHERE q.logbook_id = logbook.id AND q.deleted = 0
                    )
                    """);
        }
    }

    private void addMySqlUniqueKey(Connection conn) throws Exception {
        if (!columnExists(conn, "qso", "dup_key")) {
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        ALTER TABLE qso ADD COLUMN dup_key VARCHAR(200) GENERATED ALWAYS AS (
                          CASE WHEN deleted = 0 THEN CONCAT_WS('|', logbook_id, UPPER(callsign),
                            UPPER(COALESCE(band, '')), UPPER(COALESCE(mode, '')),
                            DATE_FORMAT(qso_time_utc, '%Y-%m-%dT%H:%i:%s')) ELSE NULL END
                        ) VIRTUAL
                        """);
            }
        }
        if (!indexExists(conn, "qso", "uk_qso_dup")) {
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE UNIQUE INDEX uk_qso_dup ON qso (dup_key)");
            }
        }
    }

    private boolean columnExists(Connection conn, String table, String column) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?
                """)) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private boolean indexExists(Connection conn, String table, String index) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?
                """)) {
            ps.setString(1, table);
            ps.setString(2, index);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }
}