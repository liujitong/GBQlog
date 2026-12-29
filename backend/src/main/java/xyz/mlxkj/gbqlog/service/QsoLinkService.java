package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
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
    private final CallsignMapper callsignMapper;
    private final QslCardMapper qslCardMapper;
    private final StationMapper stationMapper;
    private final AccessService accessService;
    private final QsoTokenService tokenService;
    private final MailService mailService;
    private final MailTemplateService mailTemplateService;
    private final SiteSettingsService siteSettings;
    private final AppUserMapper appUserMapper;
    private final AuditService auditService;
    private final MiniProgramCodeService miniProgramCodeService;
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
        m.put("callsign", q.getCallsign());
        return m;
    }

    /** QSO 通联确认/卡片签收的小程序码（需配置微信小程序 AppID/AppSecret）。 */
    public Map<String, Object> qsoMiniProgramCode(Long id, String kind, AuthUser user) {
        Qso q = require(id, user);
        accessService.requireWrite(q.getLogbookId(), user);
        boolean cardMode = "sign".equalsIgnoreCase(kind) || "card".equalsIgnoreCase(kind)
                || "qso-card".equalsIgnoreCase(kind);
        String token = tokenService.create(id);
        Map<String, Object> out = miniProgramCodeService.generate(
                cardMode ? MiniProgramCodeService.TARGET_QSO_CARD : MiniProgramCodeService.TARGET_QSO_CONFIRM,
                token);
        auditService.log("QSO_MP_CODE_GENERATE", "qso", id,
                cardMode ? "生成通联卡片签收小程序码" : "生成通联确认小程序码");
        return out;
    }

    /** 寄出卡片签收的小程序码（主键是 qsl_card，支持 eyeball 卡）。 */
    public Map<String, Object> cardMiniProgramCode(Long cardId, AuthUser user) {
        QslCard card = requireCard(cardId, user);
        if (!"OUT".equalsIgnoreCase(card.getDirection())) {
            throw new BizException(400, "只有寄出卡才有签收链接");
        }
        String token = tokenService.createCard(card.getId());
        Map<String, Object> out = miniProgramCodeService.generate(
                MiniProgramCodeService.TARGET_CARD_SIGN, token);
        auditService.log("QSL_MP_CODE_GENERATE", "qsl_card", cardId, "生成卡片签收小程序码");
        return out;
    }

    /** 把确认或签收链接发到对方邮箱。 */
    public Map<String, Object> send(Long id, QsoDtos.SendLinkRequest req, AuthUser user) {
        Qso q = require(id, user);
        accessService.requireWrite(q.getLogbookId(), user);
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

        AppUser operator = q.getOperatorUserId() == null ? null
                : appUserMapper.selectById(q.getOperatorUserId());
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("operatorNickname", operator == null ? stationCallsign
                : (hasText(operator.getNickname()) ? operator.getNickname() : operator.getUsername()));
        vars.put("operatorUsername", operator == null ? "" : nvl(operator.getUsername()));
        vars.put("operatorCallsign", stationCallsign);
        vars.put("stationCallsign", stationCallsign);
        vars.put("stationName", st == null ? "" : nvl(st.getName()));
        vars.put("stationQth", st == null ? "" : nvl(st.getQth()));
        vars.put("stationAddress", callsignAddress(st == null ? null : st.getCallsign()));
        vars.put("stationGrid", st == null ? "" : nvl(st.getGrid()));
        vars.put("stationProvince", st == null ? "" : nvl(st.getState()));
        vars.put("stationCountry", st == null ? "" : nvl(st.getCountry()));
        vars.put("stationCqZone", st == null || st.getCqZone() == null ? "" : String.valueOf(st.getCqZone()));
        vars.put("stationItuZone", st == null || st.getItuZone() == null ? "" : String.valueOf(st.getItuZone()));
        vars.put("qsoCallsign", nvl(q.getCallsign()));
        vars.put("qsoName", nvl(q.getName()));
        vars.put("qsoEmail", nvl(q.getEmail()));
        vars.put("qsoDate", q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toLocalDate().toString());
        vars.put("qsoTimeUtc", time);
        vars.put("qsoFreqMhz", q.getFreqMhz() == null ? "" : q.getFreqMhz().stripTrailingZeros().toPlainString());
        vars.put("qsoBand", nvl(q.getBand()));
        vars.put("qsoMode", nvl(q.getMode()));
        vars.put("qsoSubmode", nvl(q.getSubmode()));
        vars.put("qsoTxPower", q.getTxPower() == null ? "" : q.getTxPower().stripTrailingZeros().toPlainString() + " W");
        vars.put("qsoRstSent", nvl(q.getRstSent()));
        vars.put("qsoRstRecv", nvl(q.getRstRecv()));
        vars.put("qsoQth", nvl(q.getQth()));
        vars.put("qsoGrid", nvl(q.getGrid()));
        vars.put("qsoCountry", nvl(q.getCountry()));
        vars.put("qsoState", nvl(q.getState()));
        vars.put("qsoCont", nvl(q.getCont()));
        vars.put("qsoCqZone", q.getCqz() == null ? "" : String.valueOf(q.getCqz()));
        vars.put("qsoItuZone", q.getItuz() == null ? "" : String.valueOf(q.getItuz()));
        vars.put("qsoIota", nvl(q.getIota()));
        vars.put("qsoSota", nvl(q.getSotaRef()));
        vars.put("qsoPota", nvl(q.getPotaRef()));
        vars.put("qsoPropMode", nvl(q.getPropMode()));
        vars.put("qsoSatName", nvl(q.getSatName()));
        vars.put("qsoSatMode", nvl(q.getSatMode()));
        vars.put("qsoQslVia", nvl(q.getQslVia()));
        vars.put("qsoQslSent", nvl(q.getQslSent()));
        vars.put("qsoQslRcvd", nvl(q.getQslRcvd()));
        vars.put("qsoNote", nvl(q.getRemark()));
        vars.put("qsoExtra", hasText(q.getSatName()) ? " · 卫星 " + q.getSatName() : "");
        vars.put("confirmUrl", confirmUrl);
        vars.put("signUrl", signUrl);
        vars.put("customNote", hasText(req.note())
                ? "<div style=\"margin-top:16px;padding:12px 14px;background:#fff7ed;border:1px solid #fed7aa;border-radius:10px;color:#9a3412\">"
                + escapeNote(req.note().trim()) + "</div>" : "");
        vars.put("siteName", String.valueOf(siteSettings.publicView().getOrDefault("name", "GBQlog")));

        String templateType;
        if ("sign".equals(kind)) {
            templateType = q.getConfirmedAt() != null ? "signConfirmed" : "sign";
        } else {
            if (q.getConfirmedAt() != null) {
                throw new BizException(400, "该通联已确认，无需再发送确认链接");
            }
            templateType = "confirm";
        }
        mailTemplateService.send(templateType, to, req.lang(), vars);
        auditService.log("QSO_LINK_SEND", "qso", id,
                ("sign".equals(kind) ? "签收链接" : "确认链接") + "发送至 " + MailService.maskEmail(to));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", true);
        out.put("kind", kind);
        out.put("to", MailService.maskEmail(to));
        return out;
    }

    /** 卡片签收链接：主键是 qsl_card，不要求关联 QSO（支持 eyeball 卡）。 */
    public Map<String, Object> cardLink(Long cardId, AuthUser user) {
        QslCard card = requireCard(cardId, user);
        if (!"OUT".equalsIgnoreCase(card.getDirection())) {
            throw new BizException(400, "只有寄出卡才有签收链接");
        }
        String base = baseUrl();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("qslNo", card.getQslNo());
        m.put("contactCallsign", card.getContactCallsign());
        m.put("signUrl", base + "/public/card/" + tokenService.createCard(card.getId()));
        return m;
    }

    /** 发送卡片签收链接到对方邮箱。 */
    public Map<String, Object> sendCardSign(Long cardId, QsoDtos.SendLinkRequest req, AuthUser user) {
        QslCard card = requireCard(cardId, user);
        if (!"OUT".equalsIgnoreCase(card.getDirection())) {
            throw new BizException(400, "只有寄出卡才能发送签收链接");
        }
        if (card.getSignedAt() != null) {
            throw new BizException(400, "该卡片已经签收");
        }
        String to = req.email() == null ? "" : req.email().trim();
        if (!to.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BizException(400, "请填写正确的邮箱地址");
        }
        rateLimit(cardId, "cardsign");
        Qso q = card.getQsoId() == null ? null : qsoMapper.selectById(card.getQsoId());
        Station st = q == null ? null : (q.getStationId() == null ? null : stationMapper.selectById(q.getStationId()));
        String stationCallsign = st == null ? (q == null ? "" : nvl(q.getStationCallsign()))
                : st.getCallsign();
        AppUser operator = card.getOperatorUserId() == null ? null
                : appUserMapper.selectById(card.getOperatorUserId());
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("operatorNickname", operator == null ? stationCallsign
                : (hasText(operator.getNickname()) ? operator.getNickname() : operator.getUsername()));
        vars.put("operatorUsername", operator == null ? "" : nvl(operator.getUsername()));
        vars.put("operatorCallsign", stationCallsign);
        vars.put("stationCallsign", stationCallsign);
        vars.put("stationName", st == null ? "" : nvl(st.getName()));
        vars.put("stationQth", st == null ? "" : nvl(st.getQth()));
        vars.put("stationGrid", st == null ? "" : nvl(st.getGrid()));
        vars.put("qsoCallsign", nvl(card.getContactCallsign()));
        vars.put("qsoName", q == null ? "" : nvl(q.getName()));
        vars.put("qsoEmail", q == null ? "" : nvl(q.getEmail()));
        vars.put("qsoDate", q == null || q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toLocalDate().toString());
        vars.put("qsoTimeUtc", q == null || q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().format(UTC_FMT) + " UTC");
        vars.put("qsoFreqMhz", q == null || q.getFreqMhz() == null ? "" : q.getFreqMhz().stripTrailingZeros().toPlainString());
        vars.put("qsoBand", q == null ? "" : nvl(q.getBand()));
        vars.put("qsoMode", q == null ? "" : nvl(q.getMode()));
        vars.put("qsoSubmode", q == null ? "" : nvl(q.getSubmode()));
        vars.put("qsoTxPower", q == null || q.getTxPower() == null ? "" : q.getTxPower().stripTrailingZeros().toPlainString() + " W");
        vars.put("qsoRstSent", q == null ? "" : nvl(q.getRstSent()));
        vars.put("qsoRstRecv", q == null ? "" : nvl(q.getRstRecv()));
        vars.put("qsoQth", q == null ? "" : nvl(q.getQth()));
        vars.put("qsoGrid", q == null ? "" : nvl(q.getGrid()));
        vars.put("qsoCountry", q == null ? "" : nvl(q.getCountry()));
        vars.put("qsoState", q == null ? "" : nvl(q.getState()));
        vars.put("qsoCont", q == null ? "" : nvl(q.getCont()));
        vars.put("qsoCqZone", q == null || q.getCqz() == null ? "" : String.valueOf(q.getCqz()));
        vars.put("qsoItuZone", q == null || q.getItuz() == null ? "" : String.valueOf(q.getItuz()));
        vars.put("qsoIota", q == null ? "" : nvl(q.getIota()));
        vars.put("qsoSota", q == null ? "" : nvl(q.getSotaRef()));
        vars.put("qsoPota", q == null ? "" : nvl(q.getPotaRef()));
        vars.put("qsoPropMode", q == null ? "" : nvl(q.getPropMode()));
        vars.put("qsoSatName", q == null ? "" : nvl(q.getSatName()));
        vars.put("qsoSatMode", q == null ? "" : nvl(q.getSatMode()));
        vars.put("qsoQslVia", nvl(card.getQslVia()));
        vars.put("qsoQslSent", q == null ? "" : nvl(q.getQslSent()));
        vars.put("qsoQslRcvd", q == null ? "" : nvl(q.getQslRcvd()));
        vars.put("qsoNote", card.getNote() == null ? "" : card.getNote());
        vars.put("qsoExtra", "");
        vars.put("confirmUrl", baseUrl() + "/public/card/" + tokenService.createCard(card.getId()));
        vars.put("signUrl", baseUrl() + "/public/card/" + tokenService.createCard(card.getId()));
        vars.put("customNote", hasText(req.note())
                ? "<div style=\"margin-top:16px;padding:12px 14px;background:#fff7ed;border:1px solid #fed7aa;border-radius:10px;color:#9a3412\">"
                + escapeNote(req.note().trim()) + "</div>" : "");
        vars.put("siteName", String.valueOf(siteSettings.publicView().getOrDefault("name", "GBQlog")));
        mailTemplateService.send("sign", to, req.lang(), vars);
        auditService.log("CARD_LINK_SEND", "qsl_card", cardId,
                "签收链接发送至 " + MailService.maskEmail(to));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", true);
        out.put("kind", "sign");
        out.put("to", MailService.maskEmail(to));
        return out;
    }

    private QslCard requireCard(Long id, AuthUser user) {
        QslCard card = qslCardMapper.selectById(id);
        if (card == null) {
            throw BizException.notFound("QSL 卡片");
        }
        accessService.requireWrite(card.getLogbookId(), user);
        if (!accessService.canManage(card.getLogbookId(), user)
                && !user.id().equals(card.getOperatorUserId())) {
            throw BizException.forbidden("只能操作自己维护的卡片");
        }
        return card;
    }

    /** 呼号级 QSL 通信地址（台站不再保存通信地址）。 */
    private String callsignAddress(String stationCallsign) {
        if (!hasText(stationCallsign)) return "";
        String base = xyz.mlxkj.gbqlog.util.Callsigns.of(stationCallsign).base();
        var cs = callsignMapper.selectOne(com.baomidou.mybatisplus.core.toolkit.Wrappers
                .<xyz.mlxkj.gbqlog.domain.entity.Callsign>lambdaQuery()
                .eq(xyz.mlxkj.gbqlog.domain.entity.Callsign::getCallsign, base).last("LIMIT 1"));
        return cs == null ? "" : nvl(cs.getQslAddress());
    }

    private static String escapeNote(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private Qso require(Long id, AuthUser user) {
        Qso q = qsoMapper.selectById(id);
        if (q == null || Boolean.TRUE.equals(q.getDeleted())) {
            throw BizException.notFound("通联记录");
        }
        accessService.requireRead(q.getLogbookId(), user);
        if (accessService.OPERATOR.equals(accessService.role(q.getLogbookId(), user))
                && !user.id().equals(q.getOperatorUserId())) {
            throw BizException.forbidden("只能操作自己录入的通联");
        }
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
