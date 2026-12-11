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
}
