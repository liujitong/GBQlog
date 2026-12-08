package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 公开卡片签收页：签收链接绑定 qsl_card，可支持没有 QSO 的 eyeball 卡片。 */
@Service
@RequiredArgsConstructor
public class PublicCardService {

    private final QsoTokenService tokenService;
    private final QslCardMapper cardMapper;
    private final QsoMapper qsoMapper;
    private final LogbookMapper logbookMapper;
    private final StationMapper stationMapper;
    private final CallsignMapper callsignMapper;
    private final AuditService auditService;

    public Map<String, Object> view(String token) {
        QslCard card = require(token);
        if (!"OUT".equalsIgnoreCase(card.getDirection())) {
            throw new BizException(400, "该卡片不是寄出卡，无需签收");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("qslNo", card.getQslNo());
        m.put("signed", card.getSignedAt() != null);
        m.put("signedAt", card.getSignedAt());
        m.put("signedBy", card.getSignedBy());
        m.put("qslVia", card.getQslVia() == null ? "" : card.getQslVia());
        m.put("contactCallsign", card.getContactCallsign() == null ? "" : card.getContactCallsign());
        Qso qso = card.getQsoId() == null ? null : qsoMapper.selectById(card.getQsoId());
        Logbook lb = card.getLogbookId() == null ? null : logbookMapper.selectById(card.getLogbookId());
        Station st = lb == null || lb.getStationId() == null ? null : stationMapper.selectById(lb.getStationId());
        m.put("stationCallsign", st == null ? (lb == null ? "" : lb.getCallsign()) : st.getCallsign());
        m.put("stationName", st == null ? "" : st.getName());
        m.put("qsoCallsign", qso == null ? (lb == null ? "" : lb.getCallsign()) : qso.getStationCallsign());
        m.put("qsoDate", qso == null || qso.getQsoTimeUtc() == null ? "" : qso.getQsoTimeUtc().toLocalDate().toString());
        m.put("qsoBand", qso == null ? "" : nullToEmpty(qso.getBand()));
        m.put("qsoMode", qso == null ? "" : nullToEmpty(qso.getMode()));
        m.put("eyeball", qso == null);
        Callsign bound = null;
        if (lb != null) {
            bound = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                    .eq(Callsign::getCallsign, lb.getCallsign()).last("LIMIT 1"));
        }
        m.put("addressConfigured", bound != null && bound.getQslAddress() != null);
        return m;
    }

    @Transactional
    public void sign(String token, String callsign, String qslVia, String note) {
        QslCard card = require(token);
        if (!"OUT".equalsIgnoreCase(card.getDirection())) {
            throw new BizException(400, "该卡片不是寄出卡，无需签收");
        }
        if (card.getSignedAt() != null) {
            throw new BizException(400, "该卡片已经签收过了");
        }
        String by = callsign == null ? "" : callsign.trim().toUpperCase(Locale.ROOT);
        if (by.isEmpty()) {
            throw new BizException(400, "请填写签收人呼号");
        }
        if (card.getContactCallsign() != null && !card.getContactCallsign().isBlank()
                && !card.getContactCallsign().equalsIgnoreCase(by)) {
            throw new BizException(400, "签收人与收件呼号不匹配");
        }
        // 发卡方式已经登记时，签收渠道必须与发卡方式一致；只有未登记时才允许对方选择。
        String via = card.getQslVia();
        if (via == null || via.isBlank()) {
            via = normalizeVia(qslVia);
            if (via == null) {
                throw new BizException(400, "请选择收卡方式");
            }
            card.setQslVia(via);
        }
        card.setStatus("SIGNED");
        card.setSignedAt(Times.now());
        card.setSignedBy(by);
        if (note != null && !note.isBlank()) {
            card.setNote(note.trim().length() > 255 ? note.trim().substring(0, 255) : note.trim());
        }
        cardMapper.updateById(card);

        // 只写“对方已签收我方卡片”；不碰 QSO 的 qsl_rcvd（我收到对方卡片是另一件事）。
        if (card.getQsoId() != null) {
            Qso qso = qsoMapper.selectById(card.getQsoId());
            if (qso != null && qso.getSignedAt() == null) {
                qso.setSignedAt(card.getSignedAt());
                qsoMapper.updateById(qso);
            }
        }
        auditService.log("CARD_PUBLIC_SIGN", "qsl_card", card.getId(),
                card.getQslNo() + " 由 " + by + " 签收");
    }

    private QslCard require(String token) {
        Long id = tokenService.parseCard(token);
        QslCard card = cardMapper.selectById(id);
        if (card == null) {
            throw new BizException(404, "卡片不存在或链接已失效");
        }
        return card;
    }

    private static String normalizeVia(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        String s = v.trim().toUpperCase(Locale.ROOT);
        return switch (s) {
            case "B", "BUREAU" -> "B";
            case "D", "DIRECT", "H", "HAND" -> "D";
            case "E", "ELECTRONIC" -> "E";
            case "M", "MANAGER" -> "M";
            default -> null;
        };
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}