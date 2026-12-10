package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import xyz.mlxkj.gbqlog.domain.entity.RefDataStatus;
import xyz.mlxkj.gbqlog.domain.entity.RefSatellite;
import xyz.mlxkj.gbqlog.mapper.RefDataStatusMapper;
import xyz.mlxkj.gbqlog.mapper.RefSatelliteMapper;
import xyz.mlxkj.gbqlog.util.SatelliteNames;
import xyz.mlxkj.gbqlog.util.Times;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 参考数据更新：业余卫星 / POTA 公园。
 *
 * <p>卫星来自 CelesTrak amateur 分组（NORAD GP JSON）；POTA 来自 pota.app 的全量 CSV。
 * 更新失败保留旧数据，状态写入 ref_data_status。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SatelliteDataService {

    private static final String SAT_URL =
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=amateur&FORMAT=json";
    private static final String POTA_URL = "https://pota.app/all_parks_ext.csv";

    private final RefSatelliteMapper satelliteMapper;
    private final RefDataStatusMapper statusMapper;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("satellites", statusOf("SATELLITE", satelliteMapper.selectCount(null)));
        m.put("pota", statusOf("POTA", countPota()));
        return m;
    }

    private Map<String, Object> statusOf(String type, Long count) {
        RefDataStatus st = statusMapper.selectById(type);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", count == null ? 0 : count);
        m.put("lastUpdated", st == null ? null : st.getLastUpdated());
        m.put("lastStatus", st == null ? null : st.getLastStatus());
        return m;
    }

    private long countPota() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM ref_pota_park", Long.class);
        return n == null ? 0 : n;
    }

    public List<Map<String, Object>> satellites() {
        // 下拉统一显示 LoTW 标识（ARISS / AO-73 / SO-50），历史全名在读取时归一
        Map<String, Map<String, Object>> byName = new java.util.TreeMap<>();
        for (RefSatellite s : satelliteMapper.selectList(
                Wrappers.<RefSatellite>lambdaQuery().orderByAsc(RefSatellite::getName))) {
            String name = SatelliteNames.canonical(s.getName());
            if (name == null || name.isBlank() || byName.containsKey(name)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("noradId", s.getNoradId());
            byName.put(name, m);
        }
        return new ArrayList<>(byName.values());
    }

    @Transactional
    public Map<String, Object> refreshSatellites() {
        try {
            JsonNode arr = json.readTree(get(SAT_URL));
            List<Object[]> rows = new ArrayList<>();
            LocalDateTime now = Times.now();
            java.util.LinkedHashMap<String, Integer> byName = new java.util.LinkedHashMap<>();
            for (JsonNode n : arr) {
                String raw = n.path("OBJECT_NAME").asText("").trim();
                if (raw.isEmpty()) {
                    continue;
                }
                String name = SatelliteNames.canonical(raw);
                int norad = n.path("NORAD_CAT_ID").asInt(0);
                byName.putIfAbsent(name, norad == 0 ? null : norad);
            }
            for (var e : byName.entrySet()) {
                rows.add(new Object[]{e.getKey(), e.getValue(), now});
            }
            jdbc.update("DELETE FROM ref_satellite");
            if (!rows.isEmpty()) {
                jdbc.batchUpdate("INSERT INTO ref_satellite (name, norad_id, updated_at) VALUES (?,?,?)", rows);
            }
            saveStatus("SATELLITE", rows.size(), "成功：" + rows.size() + " 颗");
            return Map.of("count", rows.size(), "message", "卫星数据已更新：" + rows.size() + " 颗");
        } catch (Exception e) {
            log.warn("更新业余卫星数据失败", e);
            saveStatus("SATELLITE", satelliteMapper.selectCount(null), "失败：" + e.getMessage());
            throw new IllegalStateException("更新卫星数据失败：" + e.getMessage(), e);
        }
    }

    @Transactional
    public Map<String, Object> refreshPota() {
        try {
            String body = get(POTA_URL);
            List<Object[]> rows = new ArrayList<>();
            LocalDateTime now = Times.now();
            // CSV 库：https://commons.apache.org/proper/commons-csv/
            // 替代旧的正则匹配：POTA 字段可能含逗号、引号或换行，正则只能处理最简单的情况。
            try (CSVParser parser = CSVParser.parse(body, CSVFormat.DEFAULT)) {
                boolean header = true;
                for (CSVRecord record : parser) {
                    if (header) {
                        header = false;
                        continue;
                    }
                    if (record.size() < 3 || record.get(0).isBlank()) {
                        continue;
                    }
                    boolean active = "1".equals(record.get(2).trim())
                            || "true".equalsIgnoreCase(record.get(2).trim());
                    Double lat = record.size() > 5 ? parseDouble(record.get(5)) : null;
                    Double lon = record.size() > 6 ? parseDouble(record.get(6)) : null;
                    rows.add(new Object[]{record.get(0).trim(), record.get(1).trim(), active, lat, lon, now});
                }
            }
            jdbc.update("DELETE FROM ref_pota_park");
            if (!rows.isEmpty()) {
                jdbc.batchUpdate(
                        "INSERT INTO ref_pota_park (reference,name,active,latitude,longitude,updated_at) VALUES (?,?,?,?,?,?)",
                        rows);
            }
            saveStatus("POTA", rows.size(), "成功：" + rows.size() + " 个公园");
            return Map.of("count", rows.size(), "message", "POTA 数据已更新：" + rows.size() + " 个公园");
        } catch (Exception e) {
            log.warn("更新 POTA 数据失败", e);
            saveStatus("POTA", countPota(), "失败：" + e.getMessage());
            throw new IllegalStateException("更新 POTA 数据失败：" + e.getMessage(), e);
        }
    }

    private void saveStatus(String type, long count, String status) {
        RefDataStatus st = new RefDataStatus();
        st.setDataType(type);
        st.setItemCount(count);
        st.setLastUpdated(Times.now());
        st.setLastStatus(status.length() > 240 ? status.substring(0, 240) : status);
        if (statusMapper.selectById(type) == null) {
            statusMapper.insert(st);
        } else {
            statusMapper.updateById(st);
        }
    }

    private String get(String url) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(120))
                .header("User-Agent", "GBQlog/refdata")
                .GET().build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode());
        }
        return resp.body();
    }

    private static Double parseDouble(String s) {
        try {
            return s == null || s.isBlank() ? null : Double.parseDouble(s.trim());
        } catch (Exception e) {
            return null;
        }
    }
}
