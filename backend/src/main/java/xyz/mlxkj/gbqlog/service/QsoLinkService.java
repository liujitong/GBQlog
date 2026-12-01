package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 把公开确认 / 卡片签收链接发给对方台。
 *
 * <p>链接一律由后端用 {@code GBQLOG_PUBLIC_URL} 拼出完整地址，前端不自己拼，
 * 避免「复制出来是 localhost」这类问题。两个链接指向两个独立页面：
 * 确认通联（{@code /public/qso/{token}}）与卡片签收（{@code /public/qso/{token}/card}）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QsoLinkService {

    private static final DateTimeFormatter UTC_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 同一条 QSO 同一类链接，一小时最多发 6 封，防手滑连点。 */
    private static final int SEND_LIMIT = 6;
    private static final Duration SEND_WINDOW = Duration.ofHours(1);

    private final QsoMapper qsoMapper;
    private final StationMapper stationMapper;
    private final AccessService accessService;
    private final QsoTokenService tokenService;
    private final MailService mailService;
    private final AuditService auditService;
    private final AppProperties props;

    /** qsoId:kind -> 窗口内的发送时间 */
    private final Map<String, Deque<LocalDateTime>> sendHits = new ConcurrentHashMap<>();

    /** 返回这条 QSO 的两个公开链接（确认 / 签收）。 */
    public Map<String, Object> links(Long id, AuthUser user) {
        Qso q = require(id, user);
        String token = tokenService.create(id);
        String base = baseUrl();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("confirmUrl", base + "/public/qso/" + token);
        m.put("signUrl", base + "/public/qso/" + token + "/card");
        m.put("callsign", q.getCallsign());
        return m;
    }

    /** 把确认或签收链接发到对方邮箱。 */
    public Map<String, Object> send(Long id, QsoDtos.SendLinkRequest req, AuthUser user) {
        Qso q = require(id, user);
        String kind = "sign".equalsIgnoreCase(req.kind()) ? "sign" : "confirm";
        String to = req.email() == null ? "" : req.email().trim();
        if (!to.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BizException(400, "请填写正确的邮箱地址");
        }
        rateLimit(id, kind);

        Station st = q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
        String stationCallsign = st != null && hasText(st.getCallsign())
                ? st.getCallsign() : nvl(q.getStationCallsign());
        String time = q.getQsoTimeUtc() == null ? ""
                : q.getQsoTimeUtc().format(UTC_FMT) + " UTC";
        String bandMode = joinNonBlank(" ", q.getBand(), q.getMode());

        String token = tokenService.create(id);
        String base = baseUrl();
        String confirmUrl = base + "/public/qso/" + token;
        String signUrl = base + "/public/qso/" + token + "/card";

        StringBuilder body = new StringBuilder();
        if (hasText(req.note())) {
            body.append(req.note().trim()).append("\n\n");
        }
        if ("sign".equals(kind)) {
            body.append("老朋友你好：\n Hello OM,\n\n");
            body.append(" 你的 QSL 卡片已经寄出").append(hasText(time) ? "（通联：" : "（通联：")
                    .append(nvl(q.getCallsign())).append(' ').append(time)
                    .append(bandMode.isEmpty() ? "" : " " + bandMode).append("）。\n");
            body.append(" 收到卡片后，麻烦你在下面这个页面点一下签收：\n   ").append(signUrl).append('\n');
            body.append(" 如果还没确认过这次通联，也可以顺便确认一下：\n   ").append(confirmUrl).append('\n');
        } else {
            body.append("老朋友你好：\n Hello OM,\n\n");
            body.append(" 我的日志里记录了这次通联：").append(stationCallsign).append(" ⇄ ")
                    .append(nvl(q.getCallsign())).append(' ').append(time)
                    .append(bandMode.isEmpty() ? "" : " " + bandMode).append('\n');
            body.append(" 麻烦你确认一下这次通联是否真实发生：\n   ").append(confirmUrl).append('\n');
            body.append(" 收到实寄 QSL 卡片后，也可以在这里签收：\n   ").append(signUrl).append('\n');
        }
        body.append("\n 两个链接各自独立，确认通联与签收卡片互不影响。\n\n 73!\n ")
                .append(stationCallsign);

        mailService.sendText(to,
                "[GBQlog] " + ("sign".equals(kind) ? "QSL 卡片签收" : "通联确认")
                        + " - " + stationCallsign + " ⇄ " + q.getCallsign(),
                body.toString());
        auditService.log("QSO_LINK_SEND", "qso", id,
                ("sign".equals(kind) ? "签收链接" : "确认链接") + "发送至 " + MailService.maskEmail(to));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", true);
        out.put("kind", kind);
        out.put("to", MailService.maskEmail(to));
        return out;
    }

    private Qso require(Long id, AuthUser user) {
        Qso q = qsoMapper.selectById(id);
        if (q == null || Boolean.TRUE.equals(q.getDeleted())) {
            throw BizException.notFound("通联记录");
        }
        accessService.requireRead(q.getLogbookId(), user);
        return q;
    }

    private void rateLimit(Long qsoId, String kind) {
        String key = qsoId + ":" + kind;
        LocalDateTime now = Times.now();
        // 计数器只是防手滑连点，够用即可：条目太多时先挑过期的清一遍，避免内存无限涨
        if (sendHits.size() > 4096) {
            sendHits.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    while (!e.getValue().isEmpty()
                            && Duration.between(e.getValue().peekFirst(), now).compareTo(SEND_WINDOW) > 0) {
                        e.getValue().pollFirst();
                    }
                    return e.getValue().isEmpty();
                }
            });
        }
        Deque<LocalDateTime> hits = sendHits.computeIfAbsent(key, k -> new java.util.ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && Duration.between(hits.peekFirst(), now).compareTo(SEND_WINDOW) > 0) {
                hits.pollFirst();
            }
            if (hits.size() >= SEND_LIMIT) {
                throw new BizException(429, "这条通联的链接发送过于频繁，请一小时后再试");
            }
            hits.addLast(now);
        }
    }

    private String baseUrl() {
        String base = props.getPublicBaseUrl() == null ? "" : props.getPublicBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String joinNonBlank(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (hasText(p)) {
                if (sb.length() > 0) {
                    sb.append(sep);
                }
                sb.append(p);
            }
        }
        return sb.toString();
    }
}
