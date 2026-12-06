package xyz.mlxkj.gbqlog.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import xyz.mlxkj.gbqlog.util.Times;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DXCC 前缀库（cty.dat）自动更新。
 *
 * <p>数据源是 AD1C 维护的官方文件 {@code https://www.country-files.com/cty/cty.dat}，
 * 官方每月更新若干次。这里用<b>条件请求</b>（If-None-Match / If-Modified-Since）避免每次
 * 都重新下载整份文件，304 就直接跳过。</p>
 *
 * <p>更新策略：</p>
 * <ul>
 *   <li>定时任务（默认每周一 04:30）自动检查；</li>
 *   <li>管理页可手动触发；</li>
 *   <li>下载或解析失败时<b>保留旧数据</b>，只记录失败原因，不影响正常使用；</li>
 *   <li>内置 cty.txt 作为兜底，离线部署也能启动。</li>
 * </ul>
 *
 * <p>更新完成后会把结果写进 {@code dxcc_meta}（单行表），管理页据此展示版本状态。</p>
 */
@Slf4j
@Service
public class DxccUpdateService {

    private final DxccService dxccService;
    private final JdbcTemplate jdbc;
    private final RestClient client;
    private final String sourceUrl;
    private final boolean enabled;
    private final java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean(false);

    public DxccUpdateService(DxccService dxccService,
                             JdbcTemplate jdbc,
                             @Value("${gbqlog.dxcc.update-url:https://www.country-files.com/cty/cty.dat}") String sourceUrl,
                             @Value("${gbqlog.dxcc.auto-update:true}") boolean enabled) {
        this.dxccService = dxccService;
        this.jdbc = jdbc;
        this.sourceUrl = sourceUrl;
        this.enabled = enabled;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.client = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, "GBQlog/1.4 (amateur radio logbook)")
                .build();
    }

    /** 定时检查。cron 可用 {@code gbqlog.dxcc.cron} 覆盖。 */
    @Scheduled(cron = "${gbqlog.dxcc.cron:0 30 4 * * MON}", zone = "UTC")
    public void scheduledUpdate() {
        if (!enabled) {
            return;
        }
        try {
            update(false);
        } catch (Exception e) {
            log.warn("DXCC 定时更新失败（保留现有数据）：{}", e.getMessage());
        }
    }

    /**
     * 检查并更新。
     *
     * @param force true 时忽略缓存头强制下载
     * @return 结果摘要，可直接返回给管理页
     */
    public Map<String, Object> update(boolean force) {
        // 定时任务和手动“立即更新”可能同时触发；两个 DELETE+全量 INSERT 并发会触发
        // 死锁/回滚失败，所以同一时间只允许一个 DXCC 导入。
        if (!running.compareAndSet(false, true)) {
            return status("BUSY", "DXCC 正在更新，请稍后刷新");
        }
        try {
            return doUpdate(force);
        } finally {
            running.set(false);
        }
    }

    private Map<String, Object> doUpdate(boolean force) {
        Map<String, Object> meta = readMeta();
        String etag = force ? null : (String) meta.get("etag");
        String lastModified = force ? null : (String) meta.get("last_modified");

        RestClient.RequestHeadersSpec<?> spec = client.get().uri(URI.create(sourceUrl));
        if (etag != null && !etag.isBlank()) {
            spec = spec.header(HttpHeaders.IF_NONE_MATCH, etag);
        }
        if (lastModified != null && !lastModified.isBlank()) {
            spec = spec.header(HttpHeaders.IF_MODIFIED_SINCE, lastModified);
        }

        ResponseEntity<byte[]> resp;
        try {
            resp = spec.exchange((request, response) -> {
                int code = response.getStatusCode().value();
                byte[] body = code == 200 ? response.getBody().readAllBytes() : new byte[0];
                return ResponseEntity.status(code).headers(response.getHeaders()).body(body);
            }, false);
        } catch (Exception e) {
            String msg = "下载 cty.dat 失败：" + e.getMessage();
            log.warn(msg);
            writeMeta(meta, (String) meta.get("etag"), (String) meta.get("last_modified"),
                    meta.get("entity_count"), meta.get("prefix_count"), "FAILED", msg, false);
            return status("FAILED", msg);
        }

        int status = resp.getStatusCode().value();
        if (status == 304) {
            writeMeta(meta, etag, lastModified, meta.get("entity_count"), meta.get("prefix_count"),
                    "NOT_MODIFIED", "远端文件未变化", false);
            return status("NOT_MODIFIED", "远端文件未变化");
        }
        if (status != 200 || resp.getBody() == null || resp.getBody().length == 0) {
            String msg = "下载 cty.dat 返回 HTTP " + status;
            writeMeta(meta, etag, lastModified, meta.get("entity_count"), meta.get("prefix_count"),
                    "FAILED", msg, false);
            return status("FAILED", msg);
        }

        byte[] body = resp.getBody();
        int prefixes;
        try {
            prefixes = dxccService.importCty(new ByteArrayInputStream(body));
        } catch (Exception first) {
            // 并发/连接瞬断导致的 rollback 失败，换一个新连接重试一次；
            // 解析文件本身有问题时第二次仍会失败，不会破坏旧数据。
            log.warn("DXCC 首次导入失败，准备重试一次：{}", first.getMessage());
            try {
                prefixes = dxccService.importCty(new ByteArrayInputStream(body));
            } catch (Exception e) {
                String msg = "解析 cty.dat 失败（保留原有数据）：" + rootCauseMessage(e);
                log.error(msg, e);
                writeMeta(meta, etag, lastModified, meta.get("entity_count"), meta.get("prefix_count"),
                        "FAILED", msg, false);
                return status("FAILED", msg);
            }
        }
        long entities = dxccService.entityCount();
        writeMeta(meta,
                resp.getHeaders().getETag(),
                resp.getHeaders().getFirst(HttpHeaders.LAST_MODIFIED),
                (int) entities, prefixes, "SUCCESS",
                "已更新 " + entities + " 个实体 / " + prefixes + " 条前缀", true);
        log.info("DXCC 前缀库已更新：{} 个实体、{} 条前缀", entities, prefixes);
        return status("SUCCESS", "已更新 " + entities + " 个实体 / " + prefixes + " 条前缀");
    }

    /** 当前状态，管理页展示用。 */
    public Map<String, Object> status() {
        Map<String, Object> meta = readMeta();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sourceUrl", sourceUrl);
        out.put("autoUpdate", enabled);
        out.put("entityCount", dxccService.entityCount());
        out.put("prefixCount", dxccService.prefixCount());
        out.putAll(meta);
        // 数据库列是 snake_case，管理页按 camelCase 读取
        out.put("lastUpdateAt", meta.get("updated_at"));
        out.put("lastCheckedAt", meta.get("checked_at"));
        out.put("status", meta.get("status"));
        out.put("message", meta.get("message"));
        return out;
    }

    private Map<String, Object> status(String status, String message) {
        Map<String, Object> out = status();
        out.put("status", status);
        out.put("message", message);
        return out;
    }

    private static String rootCauseMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        return msg == null ? cur.getClass().getSimpleName() : msg;
    }

    private Map<String, Object> readMeta() {
        Map<String, Object> meta = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM dxcc_meta WHERE id = 1");
            if (!rows.isEmpty()) {
                meta.putAll(rows.get(0));
            }
        } catch (Exception e) {
            log.debug("读取 dxcc_meta 失败：{}", e.getMessage());
        }
        return meta;
    }

    private void writeMeta(Map<String, Object> old, String etag, String lastModified,
                           Object entityCount, Object prefixCount,
                           String status, String message, boolean updated) {
        try {
            int exists = jdbc.queryForObject("SELECT COUNT(*) FROM dxcc_meta WHERE id = 1", Integer.class);
            if (exists == 0) {
                jdbc.update("INSERT INTO dxcc_meta (id, source_url, etag, last_modified, entity_count, "
                                + "prefix_count, checked_at, updated_at, status, message) VALUES (1,?,?,?,?,?,?,?,?,?)",
                        sourceUrl, etag, lastModified, entityCount, prefixCount,
                        Times.now(), updated ? Times.now() : null, status, message);
            } else {
                jdbc.update("UPDATE dxcc_meta SET source_url = ?, etag = ?, last_modified = ?, "
                                + "entity_count = ?, prefix_count = ?, checked_at = ?, "
                                + "updated_at = CASE WHEN ? = 1 THEN ? ELSE updated_at END, "
                                + "status = ?, message = ? WHERE id = 1",
                        sourceUrl, etag, lastModified, entityCount, prefixCount, Times.now(),
                        updated ? 1 : 0, Times.now(), status, message);
            }
        } catch (Exception e) {
            log.warn("写入 dxcc_meta 失败：{}", e.getMessage());
        }
    }
}
