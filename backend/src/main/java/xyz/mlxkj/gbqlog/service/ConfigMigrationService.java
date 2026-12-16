package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统配置迁移：站点、SMTP、邮件模板、地图、QSL 图片库、用户偏好等。
 *
 * <p>只迁移配置表，不碰账号、呼号、通联、台站和日志簿；这些业务数据由
 * {@code /api/setup/import-sql} 的整库数据脚本负责。导出的 JSON 可重复导入，
 * 格式版本变化时拒绝导入，避免把不兼容的数据写进配置表。</p>
 */
@Service
@RequiredArgsConstructor
public class ConfigMigrationService {

    private static final String FORMAT = "gbqlog-config";
    private static final int VERSION = 1;
    private static final List<String> TABLES = List.of(
            "app_setting", "eqsl_template", "qsl_image", "user_setting");

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public byte[] exportConfig() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", FORMAT);
        root.put("version", VERSION);
        root.put("exportedAt", Instant.now().toString());
        Map<String, List<Map<String, Object>>> tables = new LinkedHashMap<>();
        for (String table : TABLES) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM " + table, Map.of());
            for (Map<String, Object> row : rows) {
                row.replaceAll((k, v) -> v instanceof java.sql.Timestamp ts
                        ? ts.toLocalDateTime().toString() : v);
            }
            tables.put(table, rows);
        }
        root.put("tables", tables);
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
        } catch (Exception e) {
            throw new BizException(500, "配置导出失败：" + e.getMessage());
        }
    }

    @Transactional
    public Map<String, Object> importConfig(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new BizException(400, "请选择配置文件");
        if (bytes.length > 16 * 1024 * 1024) throw new BizException(400, "配置文件不能超过 16MB");
        JsonNode root;
        try {
            root = json.readTree(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException(400, "配置文件不是有效 JSON");
        }
        if (!FORMAT.equals(root.path("format").asText()) || root.path("version").asInt() != VERSION) {
            throw new BizException(400, "配置文件格式或版本不兼容");
        }
        JsonNode tables = root.path("tables");
        if (!tables.isObject()) throw new BizException(400, "配置文件缺少 tables");

        Map<String, Integer> counts = new LinkedHashMap<>();
        // 先清空从表，再清空主配置；导入失败由事务整体回滚。
        for (int i = TABLES.size() - 1; i >= 0; i--) {
            jdbc.update("DELETE FROM " + TABLES.get(i), Map.of());
        }
        for (String table : TABLES) {
            int n = 0;
            for (JsonNode row : tables.path(table)) {
                if (!row.isObject()) continue;
                Map<String, Object> values = new LinkedHashMap<>();
                row.fields().forEachRemaining(e -> values.put(e.getKey(), nodeValue(e.getValue())));
                if (values.isEmpty()) continue;
                StringBuilder cols = new StringBuilder();
                StringBuilder vals = new StringBuilder();
                MapSqlParameterSource params = new MapSqlParameterSource();
                for (Map.Entry<String, Object> e : values.entrySet()) {
                    if (cols.length() > 0) { cols.append(", "); vals.append(", "); }
                    cols.append(e.getKey());
                    vals.append(':').append(e.getKey());
                    params.addValue(e.getKey(), e.getValue());
                }
                jdbc.update("INSERT INTO " + table + " (" + cols + ") VALUES (" + vals + ")", params);
                n++;
            }
            counts.put(table, n);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("message", "配置导入完成");
        out.put("counts", counts);
        return out;
    }

    private static Object nodeValue(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isBoolean()) return n.asBoolean();
        if (n.isIntegralNumber()) return n.asLong();
        if (n.isFloatingPointNumber()) return n.asDouble();
        String text = n.asText();
        // JDBC 导出的 datetime 统一按 ISO 文本保存；回写 MySQL 时转回 Timestamp。
        if (text.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*")) {
            try {
                return java.sql.Timestamp.valueOf(text.replace('T', ' ').substring(0, 19));
            } catch (IllegalArgumentException ignored) {
                // 普通字符串，按原值写回
            }
        }
        return text;
    }
}
