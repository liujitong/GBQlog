package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 完整迁移包：配置 + 业务数据一起导出/导入。
 *
 * <p>这是「数据迁移」唯一入口：导出一个 JSON 归档，里面包含当前 schema 的全部
 * 基础表（配置、账号、呼号、日志簿、台站、设备、QSO、卡片、审计等），
 * 导入时整体替换。导出文件用于同版本系统迁移和灾备；不包含
 * {@code flyway_schema_history}，避免把目标环境的迁移历史覆盖掉。</p>
 *
 * <p>导入在单个事务里执行，并临时关闭外键检查；任何一张表失败整体回滚。</p>
 */
@Service
@RequiredArgsConstructor
public class DataMigrationService {

    private static final String FORMAT = "gbqlog-full-migration";
    private static final int VERSION = 1;
    private static final long MAX_IMPORT_BYTES = 128L * 1024 * 1024;

    private final NamedParameterJdbcTemplate jdbc;
    private final DataSource dataSource;
    private final ObjectMapper json;

    public byte[] exportAll() {
        try {
            List<String> tables = tables();
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("format", FORMAT);
            root.put("version", VERSION);
            root.put("exportedAt", Instant.now().toString());
            Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (String table : tables) {
                List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM " + quote(table), Map.of());
                for (Map<String, Object> row : rows) {
                    row.replaceAll((k, v) -> exportValue(v));
                }
                data.put(table, rows);
                counts.put(table, rows.size());
            }
            root.put("tables", data);
            root.put("counts", counts);
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
        } catch (Exception e) {
            throw new BizException(500, "迁移包导出失败：" + rootMessage(e));
        }
    }

    @Transactional
    public Map<String, Object> importAll(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new BizException(400, "请选择迁移包");
        if (bytes.length > MAX_IMPORT_BYTES) throw new BizException(400, "迁移包不能超过 128MB");
        JsonNode root;
        try {
            root = json.readTree(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException(400, "迁移包不是有效 JSON");
        }
        if (!FORMAT.equals(root.path("format").asText()) || root.path("version").asInt() != VERSION) {
            throw new BizException(400, "迁移包格式或版本不兼容");
        }
        JsonNode tablesNode = root.path("tables");
        if (!tablesNode.isObject()) throw new BizException(400, "迁移包缺少 tables");

        List<String> current = tables();
        Map<String, String> actual = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        current.forEach(t -> actual.put(t, t));
        List<String> imported = new ArrayList<>();
        tablesNode.fieldNames().forEachRemaining(name -> {
            if (actual.containsKey(name)) imported.add(actual.get(name));
            else throw new BizException(400, "迁移包包含当前版本不存在的表：" + name);
        });
        if (imported.isEmpty()) throw new BizException(400, "迁移包没有数据表");

        boolean fkOff = false;
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, java.util.Set<String>> generated = generatedColumns(imported);
        try {
            fkOff = disableForeignKeys();
            for (int i = imported.size() - 1; i >= 0; i--) {
                jdbc.update("DELETE FROM " + quote(imported.get(i)), Map.of());
            }
            for (String table : imported) {
                int n = 0;
                for (JsonNode row : tablesNode.path(table)) {
                    if (!row.isObject()) continue;
                    Map<String, Object> values = new LinkedHashMap<>();
                    java.util.Set<String> skip = generated.getOrDefault(table.toLowerCase(java.util.Locale.ROOT),
                            java.util.Set.of());
                    row.fields().forEachRemaining(e -> {
                        if (!skip.contains(e.getKey().toLowerCase(java.util.Locale.ROOT))) {
                            values.put(e.getKey(), importValue(e.getValue()));
                        }
                    });
                    if (values.isEmpty()) continue;
                    StringBuilder cols = new StringBuilder();
                    StringBuilder vals = new StringBuilder();
                    MapSqlParameterSource params = new MapSqlParameterSource();
                    for (Map.Entry<String, Object> e : values.entrySet()) {
                        if (cols.length() > 0) { cols.append(", "); vals.append(", "); }
                        cols.append(quote(e.getKey()));
                        vals.append(':').append(e.getKey());
                        params.addValue(e.getKey(), e.getValue());
                    }
                    jdbc.update("INSERT INTO " + quote(table) + " (" + cols + ") VALUES (" + vals + ")", params);
                    n++;
                }
                counts.put(table, n);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(500, "迁移包导入失败（已整体回滚）：" + rootMessage(e));
        } finally {
            if (fkOff) enableForeignKeys();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("message", "完整迁移包导入完成");
        out.put("counts", counts);
        return out;
    }

    private List<String> tables() {
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData md = conn.getMetaData();
            String catalog = conn.getCatalog();
            String schema = conn.getSchema();
            List<String> list = new ArrayList<>();
            try (ResultSet rs = md.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name == null) continue;
                    String lower = name.toLowerCase(java.util.Locale.ROOT);
                    if (lower.startsWith("flyway_") || lower.startsWith("schema_version")) continue;
                    list.add(name);
                }
            }
            list.sort(String.CASE_INSENSITIVE_ORDER);
            return list;
        } catch (Exception e) {
            throw new BizException(500, "读取数据库表失败：" + rootMessage(e));
        }
    }

    private boolean disableForeignKeys() {
        try {
            jdbc.getJdbcOperations().execute("SET FOREIGN_KEY_CHECKS=0");
            return true;
        } catch (Exception e) {
            try {
                jdbc.getJdbcOperations().execute("SET REFERENTIAL_INTEGRITY FALSE");
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    /** 生成列（如 qso.dup_key）不能显式 INSERT，导入时必须跳过。 */
    private Map<String, java.util.Set<String>> generatedColumns(List<String> tables) {
        Map<String, java.util.Set<String>> out = new java.util.LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData md = conn.getMetaData();
            String catalog = conn.getCatalog();
            String schema = conn.getSchema();
            for (String table : tables) {
                java.util.Set<String> cols = new java.util.LinkedHashSet<>();
                try (ResultSet rs = md.getColumns(catalog, schema, table, "%")) {
                    while (rs.next()) {
                        String generated = null;
                        try {
                            generated = rs.getString("IS_GENERATEDCOLUMN");
                        } catch (Exception ignored) {
                        }
                        if ("YES".equalsIgnoreCase(generated)) {
                            cols.add(rs.getString("COLUMN_NAME").toLowerCase(java.util.Locale.ROOT));
                        }
                    }
                }
                out.put(table.toLowerCase(java.util.Locale.ROOT), cols);
            }
            return out;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private void enableForeignKeys() {
        try {
            jdbc.getJdbcOperations().execute("SET FOREIGN_KEY_CHECKS=1");
        } catch (Exception e) {
            try {
                jdbc.getJdbcOperations().execute("SET REFERENTIAL_INTEGRITY TRUE");
            } catch (Exception ignored) {
            }
        }
    }

    private static Object exportValue(Object v) {
        if (v instanceof Timestamp ts) return ts.toLocalDateTime().toString();
        if (v instanceof java.sql.Date d) return d.toString();
        return v;
    }

    private static Object importValue(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isBoolean()) return n.asBoolean();
        if (n.isIntegralNumber()) return n.asLong();
        if (n.isFloatingPointNumber()) return n.decimalValue();
        String text = n.asText();
        if (text.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*")) {
            try {
                return Timestamp.valueOf(text.replace('T', ' ').substring(0, 19));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return text;
    }

    private static String quote(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
