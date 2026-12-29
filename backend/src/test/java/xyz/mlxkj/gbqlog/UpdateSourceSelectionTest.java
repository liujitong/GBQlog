package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.service.UpdateService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateSourceSelectionTest {

    @Test
    void selectsRequestedReleaseSource() {
        UpdateService svc = new UpdateService(new AppProperties(), new ObjectMapper());
        Map<String, Object> github = Map.of("source", "github", "latest", "1.61.0", "serverUrl", "gh.jar");
        Map<String, Object> gitee = Map.of("source", "gitee", "latest", "1.60.5", "serverUrl", "gitee.jar");
        Map<String, Object> info = new java.util.LinkedHashMap<>();
        info.put("current", "1.60.0");
        info.put("latest", "1.61.0");
        info.put("source", "github");
        info.put("sources", List.of(github, gitee));

        Map<String, Object> gh = svc.selectSource(info, "github");
        assertEquals("github", gh.get("selectedSource"));
        assertEquals("1.61.0", gh.get("latest"));
        assertTrue((Boolean) gh.get("updateAvailable"));

        Map<String, Object> ge = svc.selectSource(info, "gitee");
        assertEquals("gitee", ge.get("selectedSource"));
        assertEquals("1.60.5", ge.get("latest"));
        assertEquals("gitee.jar", ge.get("serverUrl"));
        assertTrue((Boolean) ge.get("updateAvailable"));

        Map<String, Object> auto = svc.selectSource(info, "auto");
        assertEquals("auto", auto.get("selectedSource"));
        assertFalse("gitee".equals(auto.get("selectedSource")));
    }

    @Test
    void extractsAndroidApkAssetFromGitRelease() throws Exception {
        UpdateService svc = new UpdateService(new AppProperties(), new ObjectMapper());
        var json = new ObjectMapper().readTree("""
                {
                  "tag_name": "v1.80.2",
                  "name": "GBQlog 1.80.2",
                  "html_url": "https://github.com/liujitong/GBQlog/releases/tag/v1.80.2",
                  "body": "更新说明",
                  "published_at": "2026-12-29T12:00:00Z",
                  "assets": [
                    {"name": "gbqlog-server-1.80.2.jar", "browser_download_url": "https://example.test/gbqlog-server-1.80.2.jar", "size": 100},
                    {"name": "gbqlog-dist-1.80.2.tar.gz", "browser_download_url": "https://example.test/gbqlog-dist-1.80.2.tar.gz", "size": 200},
                    {"name": "gbqlog-android-1.80.2.apk", "browser_download_url": "https://example.test/gbqlog-android-1.80.2.apk", "size": 300}
                  ]
                }
                """);
        var m = UpdateService.class.getDeclaredMethod("view", com.fasterxml.jackson.databind.JsonNode.class,
                String.class, String.class);
        m.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> view = (Map<String, Object>) m.invoke(svc, json, "github", "https://github.com/");
        assertEquals("https://example.test/gbqlog-android-1.80.2.apk", view.get("apkUrl"));
        assertEquals("gbqlog-android-1.80.2.apk", view.get("apkName"));
        assertEquals(300L, view.get("apkSize"));
        assertEquals("gbqlog-server-1.80.2.jar", view.get("serverName"));
        assertEquals("gbqlog-dist-1.80.2.tar.gz", view.get("distName"));
    }
}
