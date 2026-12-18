package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 审计 IP 归属地。
 *
 * <p>优先使用 ip-api 免费中文库（无需 token，国内 IP 更准），失败时回退到
 * IPinfo 免费 HTTPS 接口（大厂备用）；结果按 IP 缓存，避免重复请求。
 * 两个接口都可能限流，所以这里只做“尽力而为”的归属地，查询失败不阻塞审计写入。</p>
 */
@Slf4j
@Service
public class GeoIpService {

    private static final Map<String, String> REGION_ZH = Map.ofEntries(
            Map.entry("Beijing", "北京"), Map.entry("Tianjin", "天津"),
            Map.entry("Hebei", "河北"), Map.entry("Shanxi", "山西"),
            Map.entry("Inner Mongolia", "内蒙古"), Map.entry("Liaoning", "辽宁"),
            Map.entry("Jilin", "吉林"), Map.entry("Heilongjiang", "黑龙江"),
            Map.entry("Shanghai", "上海"), Map.entry("Jiangsu", "江苏"),
            Map.entry("Zhejiang", "浙江"), Map.entry("Anhui", "安徽"),
            Map.entry("Fujian", "福建"), Map.entry("Jiangxi", "江西"),
            Map.entry("Shandong", "山东"), Map.entry("Henan", "河南"),
            Map.entry("Hubei", "湖北"), Map.entry("Hunan", "湖南"),
            Map.entry("Guangdong", "广东"), Map.entry("Guangxi", "广西"),
            Map.entry("Hainan", "海南"), Map.entry("Chongqing", "重庆"),
            Map.entry("Sichuan", "四川"), Map.entry("Guizhou", "贵州"),
            Map.entry("Yunnan", "云南"), Map.entry("Tibet", "西藏"),
            Map.entry("Shaanxi", "陕西"), Map.entry("Gansu", "甘肃"),
            Map.entry("Qinghai", "青海"), Map.entry("Ningxia", "宁夏"),
            Map.entry("Xinjiang", "新疆"), Map.entry("Hong Kong", "香港"),
            Map.entry("Macau", "澳门"), Map.entry("Taiwan", "台湾")
    );

    private final ObjectMapper json;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    @Value("${gbqlog.geoip.enabled:true}")
    private boolean enabled;

    public GeoIpService(ObjectMapper json) {
        this.json = json;
    }

    public String lookup(String ip) {
        if (!enabled || ip == null || ip.isBlank()) return null;
        if (isPrivate(ip)) return "局域网";
        if (cache.size() > 5000) cache.clear();
        return cache.computeIfAbsent(ip, this::resolve);
    }

    private String resolve(String ip) {
        // 国内 IP 用 ip-api 的中文库更准（例如 180.201.223.47 能到江苏南京），
        // IPinfo 作为大厂 HTTPS 备用；两者都失败时审计仍正常写入，只是没有归属地。
        String fromIpApi = tryIpApi(ip);
        if (fromIpApi != null) return fromIpApi;
        return tryIpinfo(ip);
    }

    private String tryIpinfo(String ip) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://ipinfo.io/" + ip + "/json"))
                    .timeout(Duration.ofSeconds(2))
                    .header("User-Agent", "GBQlog/audit")
                    .header("Accept-Language", "zh-CN")
                    .GET().build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return null;
            JsonNode n = json.readTree(res.body());
            String country = n.path("country").asText("");
            String region = n.path("region").asText("");
            String city = n.path("city").asText("");
            String countryZh = countryName(country);
            if ("CN".equalsIgnoreCase(country)) {
                String regionZh = REGION_ZH.getOrDefault(region, region);
                return join(countryZh, regionZh);
            }
            return join(countryZh, region, city);
        } catch (Exception e) {
            log.debug("IPinfo 查询失败 {}: {}", ip, e.getMessage());
            return null;
        }
    }

    private String tryIpApi(String ip) {
        try {
            String url = "http://ip-api.com/json/" + ip + "?lang=zh-CN&fields=status,country,regionName,city";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(2))
                    .header("User-Agent", "GBQlog/audit")
                    .GET().build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return null;
            JsonNode n = json.readTree(res.body());
            if (!"success".equals(n.path("status").asText())) return null;
            return join(n.path("country").asText(""), n.path("regionName").asText(""),
                    n.path("city").asText(""));
        } catch (Exception e) {
            log.debug("ip-api 查询失败 {}: {}", ip, e.getMessage());
            return null;
        }
    }

    private static String countryName(String code) {
        if (code == null || code.isBlank()) return "";
        try {
            String name = new Locale("", code.toUpperCase(Locale.ROOT))
                    .getDisplayCountry(Locale.SIMPLIFIED_CHINESE);
            return name == null || name.isBlank() ? code : name;
        } catch (Exception e) {
            return code;
        }
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isBlank()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.trim());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static boolean isPrivate(String ip) {
        return ip.startsWith("10.") || ip.startsWith("192.168.")
                || ip.startsWith("172.16.") || ip.startsWith("172.17.")
                || ip.startsWith("172.18.") || ip.startsWith("172.19.")
                || ip.startsWith("172.2") || ip.startsWith("172.30.")
                || ip.startsWith("172.31.") || ip.equals("127.0.0.1")
                || ip.equals("::1") || ip.startsWith("fc") || ip.startsWith("fd");
    }
}
