package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.config.AppProperties;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 检查 GitHub / Gitee Releases 是否有新版本。
 *
 * <p>只做“检查 + 提示”，不在容器内直接执行更新：容器无宿主机 Docker 权限，
 * 自更新由宿主机上的脚本完成（见 deploy/auto-update.sh）。结果缓存 10 分钟，避免触发 API 限流。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpdateService {

    private final AppProperties props;
    private final ObjectMapper json;

    @Value("${gbqlog.update.repo:liujitong/GBQlog}")
    private String repo;

    private volatile Map<String, Object> cache;
    private volatile long cacheAt;

    public Map<String, Object> check(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && cache != null && now - cacheAt < 10 * 60 * 1000L) {
            return cache;
        }
        Map<String, Object> github = fetchGithub();
        Map<String, Object> gitee = fetchGitee();
        Map<String, Object> m = newer(github, gitee);
        if (m == null) {
            m = new LinkedHashMap<>();
            m.put("ok", false);
            m.put("current", props.getVersion());
            m.put("message", "暂时无法获取 Release 信息");
        }
        m.put("current", props.getVersion());
        m.put("checkedAt", LocalDateTime.now());
        java.util.List<Map<String, Object>> sources = new java.util.ArrayList<>();
        if (github != null) sources.add(new java.util.LinkedHashMap<>(github));
        if (gitee != null) sources.add(new java.util.LinkedHashMap<>(gitee));
        m.put("sources", sources);
        String latest = String.valueOf(m.get("latest"));
        boolean available = latest != null && !"null".equals(latest) && compare(latest, props.getVersion()) > 0;
        m.put("updateAvailable", available);
        if (m.get("ok") == null) {
            m.put("ok", true);
        }
        cache = m;
        cacheAt = now;
        return m;
    }

    /** 选版本更新的那个源；版本相同时优先 GitHub。 */
    private Map<String, Object> newer(Map<String, Object> a, Map<String, Object> b) {
        if (a == null) return b;
        if (b == null) return a;
        String av = String.valueOf(a.get("latest"));
        String bv = String.valueOf(b.get("latest"));
        return compare(bv, av) > 0 ? b : a;
    }

    private Map<String, Object> fetchGithub() {
        try {
            JsonNode n = getJson("https://api.github.com/repos/" + repo + "/releases/latest");
            return view(n, "github", "https://github.com/" + repo + "/releases/tag/");
        } catch (Exception e) {
            log.warn("检查 GitHub Release 失败：{}", e.getMessage());
            return null;
        }
    }

    private Map<String, Object> fetchGitee() {
        String lower = repo.toLowerCase();
        try {
            JsonNode n = getJson("https://gitee.com/api/v5/repos/" + lower + "/releases/latest");
            return view(n, "gitee", "https://gitee.com/" + lower + "/releases/tag/");
        } catch (Exception e) {
            log.warn("检查 Gitee Release 失败：{}", e.getMessage());
            return null;
        }
    }

    private JsonNode getJson(String url) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", "GBQlog/" + props.getVersion())
                .header("Accept", "application/vnd.github+json")
                .GET().build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode());
        }
        return json.readTree(resp.body());
    }

    private Map<String, Object> view(JsonNode n, String source, String urlPrefix) {
        Map<String, Object> m = new LinkedHashMap<>();
        String tag = n.path("tag_name").asText("");
        m.put("ok", true);
        m.put("source", source);
        m.put("latest", tag.replaceFirst("^[vV]", ""));
        m.put("tag", tag);
        m.put("name", n.path("name").asText(tag));
        m.put("url", n.path("html_url").asText(urlPrefix + tag));
        m.put("notes", n.path("body").asText(""));
        m.put("publishedAt", n.path("published_at").asText(""));
        java.util.List<Map<String, Object>> assets = new java.util.ArrayList<>();
        String serverUrl = null;
        String distUrl = null;
        for (JsonNode a : n.path("assets")) {
            String name = a.path("name").asText("");
            String url = a.path("browser_download_url").asText("");
            if (name.isBlank() || url.isBlank()) continue;
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("name", name);
            am.put("url", url);
            assets.add(am);
            if (name.contains("gbqlog-server") && name.endsWith(".jar")) serverUrl = url;
            if (name.contains("gbqlog-dist") && (name.endsWith(".tar.gz") || name.endsWith(".tgz"))) distUrl = url;
        }
        m.put("assets", assets);
        m.put("serverUrl", serverUrl);
        m.put("distUrl", distUrl);
        return m;
    }

    /** 简单的点分数字比较，v1.29.0 vs 1.29.1。 */
    private int compare(String a, String b) {
        String[] x = a.replaceFirst("^[vV]", "").split("[.\\-+]");
        String[] y = b.replaceFirst("^[vV]", "").split("[.\\-+]");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? num(x[i]) : 0;
            int yi = i < y.length ? num(y[i]) : 0;
            if (xi != yi) {
                return Integer.compare(xi, yi);
            }
        }
        return 0;
    }

    private int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D.*$", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}