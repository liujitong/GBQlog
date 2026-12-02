package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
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
            "id", "callsign", "country", "band", "mode", "submode",
            "qso_time_utc", "rst_sent", "rst_recv", "grid",
            "qsl_sent", "qsl_sent_via", "qsl_rcvd", "qsl_rcvd_via",
            "lotw_rcvd", "eqsl_rcvd", "confirmed_at", "signed_at", "station_callsign"
    };

    private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");

    /** 同一链接每小时最多发 3 封，避免公开页被当成免费的邮件转发器 */
    private static final int ADDRESS_MAIL_LIMIT = 3;
    private static final Duration ADDRESS_MAIL_WINDOW = Duration.ofHours(1);

    private final LogbookMapper logbookMapper;
    private final StationMapper stationMapper;
    private final QsoMapper qsoMapper;
    private final DxccNames dxccNames;
    private final QsoTokenService tokenService;
    private final EmailService emailService;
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
            m.put("name", lb.getName());
            m.put("description", lb.getDescription() == null ? "" : lb.getDescription());
            m.put("stationCallsign", st == null ? "" : st.getCallsign());
            m.put("stationName", st == null ? "" : st.getName());
            m.put("grid", st == null || st.getGrid() == null ? "" : st.getGrid());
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
    public Map<String, Object> sendAddress(String token, String email) {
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
        String address = hasText(st.getAddress()) ? st.getAddress() : st.getQth();
        if (!hasText(address)) {
            throw new BizException(400, "本台尚未填写通信地址，请直接与操作员联系");
        }

        StringBuilder body = new StringBuilder();
        body.append("老朋友你好：\n");
        body.append(" Hello OM,\n\n");
        body.append(" 非常感谢你与我通联，我的通信地址如下\n");
        body.append(" Thank you for your QSO. This is my address:\n\n");
        body.append("   ").append(address).append(' ').append(st.getCallsign()).append("<收>\n");
        if (hasText(st.getName())) {
            body.append("   ").append(st.getName()).append('\n');
        }
        body.append('\n');
        body.append(" 你我的通联记录：").append(nvl(q.getCallsign()))
                .append("  ").append(q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toString().replace('T', ' '))
                .append(" UTC  ").append(nvl(q.getBand()))
                .append(' ').append(nvl(q.getMode())).append('\n');
        body.append(" 如需 QSL 卡片，请来信注明你的呼号与邮寄地址。\n\n");
        body.append(" 73!\n");
        body.append(' ').append(st.getCallsign()).append('\n');

        emailService.sendText(to, "我的通信地址 / My QSL address - " + st.getCallsign(), body.toString());
        auditService.log("PUBLIC_ADDRESS_MAIL", "qso", q.getId(),
                "访客索取通信地址，已发送至 " + maskEmail(to));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", true);
        out.put("to", maskEmail(to));
        return out;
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
