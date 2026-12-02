package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.Spot;
import xyz.mlxkj.gbqlog.mapper.SpotMapper;
import xyz.mlxkj.gbqlog.util.Times;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 呼号 Spot 聚合器：作为消费者从 POTA、PSK Reporter 等公开源拉取，按站点配置的呼号过滤后入库。
 *
 * <p>所有源都在服务端按呼号做客户端过滤；同一条 Spot 按「源+呼号+spotter+频率+时间」去重。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpotService {

    private static final int MAX_PER_POLL = 100;

    private static final String POTA_URL = "https://api.pota.app/spot/activator";
    private static final String PSKR_URL = "https://retrieve.pskreporter.info/query?senderCallsign=";
    private static final Pattern XML_TAG = Pattern.compile("<(receptionReport|activeReceiver)\\b([^>]*)/?>");
    private static final Pattern XML_ATTR = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private final SpotMapper spotMapper;
    private final SiteSettingsService siteSettings;
    private final ObjectMapper json;

    /** 最近 Spot，公开页使用。 */
    public List<Map<String, Object>> latest(int limit) {
        int n = Math.min(Math.max(limit, 1), 200);
        String callsText = String.valueOf(siteSettings.publicView().getOrDefault("spotCallsigns", ""));
        java.util.Set<String> calls = new java.util.LinkedHashSet<>();
        for (String c : callsText.split("[,，\\s]+")) {
            if (!c.isBlank()) calls.add(c.trim().toUpperCase(Locale.ROOT));
        }
        List<Spot> rows = spotMapper.selectList(Wrappers.<Spot>lambdaQuery()
                .in(!calls.isEmpty(), Spot::getSpottedCall, calls)
                .orderByDesc(Spot::getSpottedAt).last("LIMIT " + n));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Spot s : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("source", s.getSource());
            m.put("call", s.getSpottedCall());
            m.put("spotter", s.getSpotter());
            m.put("frequency", s.getFrequency());
            m.put("mhz", s.getFrequency() == null ? null
                    : Math.round(s.getFrequency() / 1000.0) / 1000.0);
            m.put("mode", s.getMode());
            m.put("band", s.getBandName());
            m.put("reference", s.getReference());
            m.put("comment", s.getComment());
            m.put("spottedAt", s.getSpottedAt());
            out.add(m);
        }
        return out;
    }

    @Scheduled(fixedDelayString = "${gbqlog.spot.poll-ms:120000}", initialDelayString = "45000")
    public void poll() {
        try {
            refresh();
        } catch (Exception e) {
            log.warn("Spot 聚合失败", e);
        }
    }

    /** 手动刷新（管理页按钮/接口）。 */
    public synchronized Map<String, Object> refresh() {
        Map<String, Object> site = siteSettings.publicView();
        String callsText = String.valueOf(site.getOrDefault("spotCallsigns", ""));
        Set<String> calls = new java.util.LinkedHashSet<>();
        for (String c : callsText.split("[,，\\s]+")) {
            if (!c.isBlank()) {
                calls.add(c.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (calls.isEmpty()) {
            return Map.of("pota", 0, "pskreporter", 0, "message", "未配置 Spot 呼号");
        }
        String sources = String.valueOf(site.getOrDefault("spotSources", "pota,pskreporter")).toLowerCase(Locale.ROOT);
        int pota = 0;
        int psk = 0;
        if (sources.contains("pota")) {
            pota = pollPota(calls);
        }
        if (sources.contains("pskreporter")) {
            for (String call : calls) {
                psk += pollPsk(call);
            }
        }
        spotMapper.delete(Wrappers.<Spot>lambdaQuery()
                .lt(Spot::getSpottedAt, Times.now().minusDays(7)));
        log.info("Spot 刷新完成：POTA {}，PSK Reporter {}，呼号 {}", pota, psk, calls);
        return Map.of("pota", pota, "pskreporter", psk, "calls", calls);
    }

    private int pollPota(Set<String> calls) {
        try {
            JsonNode arr = json.readTree(get(POTA_URL));
            int n = 0;
            for (JsonNode s : arr) {
                String activator = s.path("activator").asText("").trim().toUpperCase(Locale.ROOT);
                if (!calls.contains(activator)) {
                    continue;
                }
                long freq = parseFreqKHz(s.path("frequency").asText(""));
                LocalDateTime at = parseTime(s.path("spotTime").asText(""));
                Spot spot = new Spot();
                spot.setSource("POTA");
                spot.setSpottedCall(activator);
                spot.setSpotter(s.path("spotter").asText(""));
                spot.setFrequency(freq);
                spot.setMode(s.path("mode").asText(""));
                spot.setBandName(bandOf(freq));
                spot.setReference(s.path("reference").asText(""));
                spot.setComment(truncate(s.path("comments").asText(""), 240));
                spot.setSpottedAt(at == null ? Times.now() : at);
                spot.setCreatedAt(Times.now());
                if (upsert(spot)) {
                    n++;
                    if (n >= MAX_PER_POLL) break;
                }
            }
            return n;
        } catch (Exception e) {
            log.warn("POTA Spot 拉取失败：{}", e.getMessage());
            return 0;
        }
    }

    private int pollPsk(String call) {
        try {
            String xml = get(PSKR_URL + URLEncoder.encode(call, StandardCharsets.UTF_8));
            Matcher tag = XML_TAG.matcher(xml);
            int n = 0;
            int processed = 0;
            while (tag.find()) {
                if (++processed > MAX_PER_POLL * 4) break;
                Map<String, String> a = new LinkedHashMap<>();
                Matcher at = XML_ATTR.matcher(tag.group(2));
                while (at.find()) {
                    a.put(at.group(1), at.group(2));
                }
                String spotter = a.getOrDefault("receiverCallsign", a.getOrDefault("callsign", ""));
                if (spotter.isBlank()) {
                    continue;
                }
                long freq = parseLong(a.get("frequency"));
                Spot spot = new Spot();
                spot.setSource("PSKReporter");
                spot.setSpottedCall(call);
                spot.setSpotter(spotter);
                spot.setFrequency(freq == 0 ? null : freq);
                spot.setMode(a.getOrDefault("mode", ""));
                spot.setBandName(freq == 0 ? null : bandOf(freq));
                spot.setReference(a.getOrDefault("locator", ""));
                spot.setComment(truncate(a.getOrDefault("decoderSoftware", ""), 240));
                // activeReceiver 没有精确时间，按轮询时间记录；同一 receiver/频率在去重键上会自然合并
                spot.setSpottedAt(Times.now());
                spot.setCreatedAt(Times.now());
                if (upsert(spot)) {
                    n++;
                    if (n >= MAX_PER_POLL) break;
                }
            }
            return n;
        } catch (Exception e) {
            log.warn("PSK Reporter 拉取 {} 失败：{}", call, e.getMessage());
            return 0;
        }
    }

    /** 同一 source+被 spot 呼号+spotter+频率 只保留一条，刷新时间而不是无限堆积。 */
    private boolean upsert(Spot spot) {
        try {
            List<Spot> duplicates = spotMapper.selectList(Wrappers.<Spot>lambdaQuery()
                    .eq(Spot::getSource, spot.getSource())
                    .eq(Spot::getSpottedCall, spot.getSpottedCall())
                    .eq(Spot::getSpotter, spot.getSpotter())
                    .eq(spot.getFrequency() != null, Spot::getFrequency, spot.getFrequency())
                    .orderByDesc(Spot::getSpottedAt)
                    .last("LIMIT 1"));
            Spot old = duplicates.isEmpty() ? null : duplicates.get(0);
            if (old != null) {
                old.setSpottedAt(spot.getSpottedAt());
                old.setMode(spot.getMode());
                old.setBandName(spot.getBandName());
                old.setReference(spot.getReference());
                old.setComment(spot.getComment());
                spotMapper.updateById(old);
            } else {
                spotMapper.insert(spot);
            }
            return true;
        } catch (org.springframework.dao.DuplicateKeyException e) {
            return false;
        } catch (Exception e) {
            log.warn("Spot 写入失败：source={} call={}", spot.getSource(), spot.getSpottedCall(), e);
            return false;
        }
    }

    private String get(String url) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "GBQlog-spot/1.0")
                .GET().build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode());
        }
        return resp.body();
    }

    private long parseFreqKHz(String v) {
        try {
            String s = v.replaceAll("[^0-9.]", "");
            if (s.isBlank()) {
                return 0;
            }
            double f = Double.parseDouble(s);
            // POTA 用 kHz；超过 1e6 视为 Hz
            return f >= 1_000_000 ? Math.round(f) : Math.round(f * 1000);
        } catch (Exception e) {
            return 0;
        }
    }

    private long parseLong(String v) {
        try {
            return Long.parseLong(v == null ? "" : v.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private LocalDateTime parseTime(String v) {
        try {
            return v == null || v.isBlank() ? null : LocalDateTime.parse(v, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception e) {
            return null;
        }
    }

    private static String bandOf(long hz) {
        if (hz <= 0) {
            return null;
        }
        double m = hz / 1_000_000.0;
        if (m >= 1.8 && m < 2.0) return "160m";
        if (m >= 3.5 && m < 4.0) return "80m";
        if (m >= 5.3 && m < 5.4) return "60m";
        if (m >= 7.0 && m < 7.3) return "40m";
        if (m >= 10.1 && m < 10.15) return "30m";
        if (m >= 14.0 && m < 14.35) return "20m";
        if (m >= 18.068 && m < 18.168) return "17m";
        if (m >= 21.0 && m < 21.45) return "15m";
        if (m >= 24.89 && m < 24.99) return "12m";
        if (m >= 28.0 && m < 29.7) return "10m";
        if (m >= 50 && m < 54) return "6m";
        if (m >= 144 && m < 148) return "2m";
        if (m >= 430 && m < 440) return "70cm";
        return null;
    }

    private static String truncate(String s, int n) {
        if (s == null) return null;
        return s.length() <= n ? s : s.substring(0, n);
    }
}