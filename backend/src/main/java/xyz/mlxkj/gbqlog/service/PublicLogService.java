package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.util.DxccNames;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 访客视角：免登录浏览「公开」日志簿，以及向台站索取通信地址。
 *
 * <p>老版本没有账号也能在首页看通联列表（{@code log/getListPublic}），
 * 新版本早期只做了「单条 QSO 的一次性链接」，把这条能力丢了。
 * 这里按日志簿重新提供，并且刻意收紧了范围：
 *
 * <ul>
 *   <li>只有 {@code visibility = PUBLIC} 的日志簿出现在列表里，默认 PRIVATE，不公开就查不到；</li>
 *   <li>接口不返回邮箱、备注、精确经纬度、台站地址等任何私人字段，只给呼号/时间/波段/模式/RST/网格；</li>
 *   <li>分页上限 200，防止被当成数据抓取接口。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PublicLogService {

    /** 公开列表里允许暴露的列，绝不 select * */
    private static final String[] SAFE_COLUMNS = {
            "id", "callsign", "country", "subdivision", "subdivision_en", "state",
            "band", "mode", "submode",
            "qso_time_utc", "rst_sent", "rst_recv", "grid",
            "qsl_sent", "qsl_sent_via", "qsl_rcvd", "qsl_rcvd_via",
            "lotw_rcvd", "eqsl_rcvd", "confirmed_at", "signed_at", "station_callsign",
            "sat_name", "prop_mode", "sat_mode"
    };

    private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");

    /** 同一链接每小时最多发 3 封，避免公开页被当成免费的邮件转发器 */
    private static final int ADDRESS_MAIL_LIMIT = 3;
    private static final Duration ADDRESS_MAIL_WINDOW = Duration.ofHours(1);

    private final LogbookMapper logbookMapper;
    private final CallsignMapper callsignMapper;
    private final StationMapper stationMapper;
    private final QsoMapper qsoMapper;
    private final QslCardMapper cardMapper;
    private final DxccNames dxccNames;
    private final QsoTokenService tokenService;
    private final EmailService emailService;
    private final MailTemplateService mailTemplateService;
    private final AppUserMapper appUserMapper;
    private final AuditService auditService;

    private final Map<String, Deque<LocalDateTime>> mailHits = new ConcurrentHashMap<>();

    /** 公开日志簿列表（只有 PUBLIC 的才出现） */
    public List<Map<String, Object>> listPublicLogbooks() {
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getVisibility, "PUBLIC")
                .orderByAsc(Logbook::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Logbook lb : books) {
            Station st = lb.getStationId() == null ? null : stationMapper.selectById(lb.getStationId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", lb.getId());
            // 公开列表只给日志簿名称与数量，不暴露台站名称/QTH/描述等无关信息
            m.put("name", lb.getName());
            m.put("qsoCount", lb.getQsoCount() == null ? 0 : lb.getQsoCount());
            out.add(m);
        }
        return out;
    }

    /** 公开日志簿的分页通联列表 */
    public Map<String, Object> page(Long logbookId, String call, String band, String mode, int page, int size) {
        Logbook lb = requirePublicLogbook(logbookId);

        int p = Math.max(1, page);
        int s = Math.min(Math.max(1, size), 200);

        QueryWrapper<Qso> w = new QueryWrapper<>();
        w.select(SAFE_COLUMNS)
                .eq("logbook_id", logbookId)
                .eq("deleted", 0);
        if (hasText(call)) {
            w.likeRight("callsign", call.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(band)) {
            w.eq("band", band.trim());
        }
        if (hasText(mode)) {
            w.eq("mode", mode.trim().toUpperCase(Locale.ROOT));
        }
        w.orderByDesc("qso_time_utc");

        IPage<Map<String, Object>> result = qsoMapper.selectMapsPage(new Page<>(p, s), w);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : result.getRecords()) {
            Object published = r.get("confirmed_at");
            boolean byCard = isYes(r.get("qsl_rcvd"));
            boolean byLotw = isYes(r.get("lotw_rcvd"));
            boolean byEqsl = isYes(r.get("eqsl_rcvd"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("id"));
            m.put("callsign", nvl(r.get("callsign")));
            m.put("country", nvl(r.get("country")));
            m.put("countryZh", dxccNames.zh(nvl(r.get("country"))));
            m.put("countryEn", dxccNames.en(nvl(r.get("country"))));
            m.put("flag", xyz.mlxkj.gbqlog.util.Flags.ofEntity(nvl(r.get("country"))));
            String iso = xyz.mlxkj.gbqlog.util.Flags.iso2Of(nvl(r.get("country")));
            m.put("flagIso2", iso == null ? null : iso.toLowerCase(java.util.Locale.ROOT));
            m.put("subdivision", nvl(r.get("subdivision")));
            m.put("subdivisionEn", nvl(r.get("subdivision_en")));
            m.put("state", nvl(r.get("state")));
            m.put("band", nvl(r.get("band")));
            m.put("mode", nvl(r.get("mode")));
            m.put("submode", nvl(r.get("submode")));
            m.put("qsoTimeUtc", r.get("qso_time_utc"));
            m.put("rstSent", nvl(r.get("rst_sent")));
            m.put("rstRecv", nvl(r.get("rst_recv")));
            m.put("grid", nvl(r.get("grid")));
            m.put("stationCallsign", nvl(r.get("station_callsign")));
            m.put("confirmed", published != null || byCard || byLotw || byEqsl);
            // 公开页的纸质卡收发/签收状态（不含地址、备注等私人信息）
            m.put("qslSent", nvl(r.get("qsl_sent")));
            m.put("qslRcvd", nvl(r.get("qsl_rcvd")));
            m.put("qslSentVia", nvl(r.get("qsl_sent_via")));
            m.put("qslRcvdVia", nvl(r.get("qsl_rcvd_via")));
            m.put("signed", r.get("signed_at") != null);
            m.put("satName", xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(nvl(r.get("sat_name"))));
            m.put("propMode", nvl(r.get("prop_mode")));
            m.put("satMode", nvl(r.get("sat_mode")));
            rows.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("logbookId", lb.getId());
        out.put("logbookName", lb.getName());
        out.put("records", rows);
        out.put("total", result.getTotal());
        out.put("page", p);
        out.put("size", s);
        return out;
    }

    /**
     * 把本台的通信地址发到访客邮箱。
     *
     * <p>与老版本 {@code getAddressEmail} 的差别：老接口无需任何凭据、邮箱直接拼在 URL 上，
     * 等于一个开放的邮件转发器。这里绑定到具体一条 QSO 的签名令牌，并做频率限制，
     * 只有拿到二维码/链接的人才能触发。
     */
    public Map<String, Object> sendAddress(String token, String email, String lang) {
        Long qsoId = tokenService.parse(token);
        Qso q = qsoMapper.selectById(qsoId);
        if (q == null || Boolean.TRUE.equals(q.getDeleted())) {
            throw new BizException(404, "链接已失效");
        }
        String to = email == null ? "" : email.trim();
        if (!EMAIL.matcher(to).matches()) {
            throw new BizException(400, "请填写正确的邮箱地址");
        }

        // 频率限制：按令牌计数，超了直接拒绝（不落库，重启即清零，够用）
        LocalDateTime now = LocalDateTime.now();
        Deque<LocalDateTime> hits = mailHits.computeIfAbsent(token, k -> new java.util.ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && Duration.between(hits.peekFirst(), now).compareTo(ADDRESS_MAIL_WINDOW) > 0) {
                hits.pollFirst();
            }
            if (hits.size() >= ADDRESS_MAIL_LIMIT) {
                throw new BizException(429, "该链接发送过于频繁，请一小时后再试");
            }
            hits.addLast(now);
        }

        Station st = stationMapper.selectById(q.getStationId());
        if (st == null) {
            throw new BizException(404, "台站信息不存在");
        }
        String base = xyz.mlxkj.gbqlog.util.Callsigns.of(st.getCallsign()).base();
        Callsign bound = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, base).last("LIMIT 1"));
        String address = bound == null ? null : bound.getQslAddress();
        if (!hasText(address)) {
            throw new BizException(400, "该呼号尚未配置 QSL 通信地址");
        }

        AppUser operator = st.getOwnerUserId() == null ? null
                : appUserMapper.selectById(st.getOwnerUserId());
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("operatorNickname", operator == null ? st.getCallsign()
                : (hasText(operator.getNickname()) ? operator.getNickname() : operator.getUsername()));
        vars.put("operatorUsername", operator == null ? "" : nvl(operator.getUsername()));
        vars.put("operatorCallsign", nvl(st.getCallsign()));
        vars.put("stationCallsign", nvl(st.getCallsign()));
        vars.put("stationName", nvl(st.getName()));
        vars.put("stationQth", nvl(st.getQth()));
        vars.put("stationAddress", address);
        vars.put("qslName", nvl(bound.getQslName()));
        vars.put("qslTelephone", nvl(bound.getQslTelephone()));
        vars.put("qslZipCode", nvl(bound.getQslZipCode()));
        vars.put("qslCountry", nvl(bound.getQslCountry()));
        vars.put("qslProvince", nvl(bound.getQslProvince()));
        vars.put("qslCity", nvl(bound.getQslCity()));
        vars.put("stationGrid", nvl(st.getGrid()));
        vars.put("stationProvince", nvl(st.getState()));
        vars.put("stationCountry", nvl(st.getCountry()));
        vars.put("stationCqZone", st.getCqZone() == null ? "" : String.valueOf(st.getCqZone()));
        vars.put("stationItuZone", st.getItuZone() == null ? "" : String.valueOf(st.getItuZone()));
        vars.put("qsoCallsign", nvl(q.getCallsign()));
        vars.put("qsoDate", q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toLocalDate().toString());
        vars.put("qsoTimeUtc", q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toString().replace('T', ' ') + " UTC");
        vars.put("qsoBand", nvl(q.getBand()));
        vars.put("qsoMode", nvl(q.getMode()));
        vars.put("qsoRstSent", nvl(q.getRstSent()));
        vars.put("qsoRstRecv", nvl(q.getRstRecv()));
        vars.put("qsoSatName", nvl(q.getSatName()));
        vars.put("qsoNote", nvl(q.getRemark()));
        vars.put("qsoExtra", hasText(q.getSatName()) ? " · 卫星 " + q.getSatName() : "");

        mailTemplateService.send("address", to, lang, vars);
        auditService.log("PUBLIC_ADDRESS_MAIL", "qso", q.getId(),
                "访客索取通信地址，已发送至 " + maskEmail(to));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", true);
        out.put("to", maskEmail(to));
        return out;
    }

    /** 公开日志簿的近期收发卡片：只给方向/状态/日期/脱敏呼号，不含卡号、邮箱、地址、备注。 */
    public Map<String, Object> cards(Long logbookId) {
        Logbook lb = requirePublicLogbook(logbookId);
        long outbound = cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId).eq(QslCard::getDirection, "OUT"));
        long inbound = cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId).eq(QslCard::getDirection, "IN"));
        long signed = cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId).eq(QslCard::getDirection, "OUT")
                .eq(QslCard::getStatus, "SIGNED"));
        long received = cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId).eq(QslCard::getDirection, "IN")
                .eq(QslCard::getStatus, "RECEIVED"));
        List<QslCard> recent = cardMapper.selectList(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId)
                .orderByDesc(QslCard::getCreatedAt)
                .last("LIMIT 12"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (QslCard c : recent) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("direction", c.getDirection());
            row.put("status", c.getStatus());
            row.put("contactCallsign", maskCall(c.getContactCallsign()));
            LocalDateTime date = c.getSignedAt() != null ? c.getSignedAt()
                    : c.getReceivedAt() != null ? c.getReceivedAt()
                    : c.getSentAt() != null ? c.getSentAt() : c.getCreatedAt();
            row.put("date", date == null ? null : date.toLocalDate());
            row.put("qslVia", c.getQslVia());
            row.put("unbound", c.getQsoId() == null);
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("outbound", outbound);
        out.put("inbound", inbound);
        out.put("signed", signed);
        out.put("received", received);
        out.put("recent", rows);
        out.put("masked", true);
        return out;
    }

    /** 公开页卡片呼号脱敏：只保留前两位，避免暴露未公开 QSO 的对方。 */
    private static String maskCall(String call) {
        if (call == null || call.isBlank()) return "***";
        String c = call.trim().toUpperCase(Locale.ROOT);
        if (c.length() <= 3) return c.substring(0, 1) + "***";
        return c.substring(0, 2) + "***";
    }

    private Logbook requirePublicLogbook(Long id) {
        Logbook lb = id == null ? null : logbookMapper.selectById(id);
        if (lb == null || !"PUBLIC".equalsIgnoreCase(lb.getVisibility())) {
            throw new BizException(404, "日志簿不存在或未公开");
        }
        return lb;
    }

    private static boolean isYes(Object v) {
        if (v == null) {
            return false;
        }
        String s = String.valueOf(v).trim().toUpperCase(Locale.ROOT);
        return "Y".equals(s) || "YES".equals(s) || "1".equals(s) || "TRUE".equals(s);
    }

    private static String nvl(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        String name = email.substring(0, at);
        String head = name.length() <= 2 ? name.substring(0, 1) : name.substring(0, 2);
        return head + "***" + email.substring(at);
    }
}
