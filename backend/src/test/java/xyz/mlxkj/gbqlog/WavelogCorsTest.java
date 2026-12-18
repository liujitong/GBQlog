package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Wavelog 兼容 API 会被第三方网页直接调用，必须返回 CORS 头。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogcors;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class WavelogCorsTest {

    @LocalServerPort
    private int port;

    @Test
    void wavelogApiPreflightAllowsThirdPartyOrigin() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + port + "/index.php/api/station_info/test"))
                .timeout(Duration.ofSeconds(5))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://wrapped.ham.moe")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization")
                .build();
        HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode());
        assertEquals("https://wrapped.ham.moe",
                res.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
    }
}