package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Texts;
import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.domain.entity.CardExchange;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.QslImage;
import xyz.mlxkj.gbqlog.domain.entity.EqslTemplate;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.domain.entity.QslCardQso;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.CardExchangeMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardQsoMapper;
import xyz.mlxkj.gbqlog.mapper.EqslTemplateMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class QslService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final QslCardMapper cardMapper;
    private final QslCardQsoMapper cardQsoMapper;
    private final QsoMapper qsoMapper;
    private final CardExchangeMapper exchangeMapper;
    private final QslImageService imageService;
    private final EqslTemplateMapper templateMapper;
    private final StationMapper stationMapper;
    private final QsoService qsoService;
    private final AccessService accessService;
    private final AuditService auditService;

    public PageResult<QslCard> page(Long logbookId, String direction, String status, String keyword,
                                    int page, int size, AuthUser user) {
        return page(logbookId, direction, status, keyword, false, page, size, user);
    }

    public PageResult<QslCard> page(Long logbookId, String direction, String status, String keyword,
                                    boolean unboundOnly, int page, int size, AuthUser user) {
        accessService.requireRead(logbookId, user);
        LambdaQueryWrapper<QslCard> w = Wrappers.<QslCard>lambdaQuery().eq(QslCard::getLogbookId, logbookId);
        if (accessService.OPERATOR.equals(accessService.role(logbookId, user))) {
            // 操作员只看自己创建/维护的卡片；访客 VIEWER 只读全量
            w.eq(QslCard::getOperatorUserId, user.id());
        }
        if (direction != null && !direction.isBlank()) {
            w.eq(QslCard::getDirection, direction.toUpperCase(Locale.ROOT));
        }
        if (status != null && !status.isBlank()) {
            w.eq(QslCard::getStatus, status.toUpperCase(Locale.ROOT));
        }
        if (unboundOnly) {
            w.isNull(QslCard::getQsoId);
        }
        if (keyword != null && !keyword.isBlank()) {
            w.and(q -> q.like(QslCard::getContactCallsign, keyword.trim().toUpperCase(Locale.ROOT))
                    .or().like(QslCard::getQslNo, keyword.trim())
                    .or().like(QslCard::getMailNo, keyword.trim())
                    .or().like(QslCard::getTrackingNo, keyword.trim())
                    .or().like(QslCard::getImageCode, keyword.trim()));
        }
        w.orderByDesc(QslCard::getId);
        Page<QslCard> result = cardMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200)), w);
        enrichImages(result.getRecords());
        enrichQsoLinks(result.getRecords());
        enrichFaces(result.getRecords());
        enrichQsoSummary(result.getRecords());
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Transactional
    public QslCard create(DomainDtos.QslRequest req, AuthUser user) {
        accessService.requireWrite(req.logbookId(), user);
        QslCard card = new QslCard();
        card.setQslNo(generateNo());
        card.setLogbookId(req.logbookId());
        card.setQsoId(req.qsoId());
        card.setDirection(req.direction().toUpperCase(Locale.ROOT));
        // 初始状态按方向区分：寄出卡从「待处理」开始，来卡从「待收」开始。
        // 这与 assertTransition 里 from == null 时的默认值保持一致。
        String initial = "IN".equals(card.getDirection()) ? "EXPECTED" : "PENDING";
        String status = req.status() == null ? initial : req.status().toUpperCase(Locale.ROOT);
        if ("IN".equals(card.getDirection()) && "SIGNED".equals(status)) {
            throw new BizException(400,
                    "来卡由本人签收，直接记 RECEIVED；SIGNED 只用于寄出卡统计对方是否签收");
        }
        card.setStatus(status);
        // 建卡时就已寄出/已签收的（补录历史），时间戳一起补齐，否则「谁没签收」统计没有依据
        if ("OUT".equals(card.getDirection())) {
            if ("SENT".equals(status) || "SIGNED".equals(status)) {
                card.setSentAt(Times.now());
            }
            if ("SIGNED".equals(status)) {
                card.setSignedAt(Times.now());
            }
        } else if ("RECEIVED".equals(status)) {
            card.setReceivedAt(req.receivedDate() == null ? Times.now()
                    : req.receivedDate().atStartOfDay());
        }
        applyMail(card, req.mailWay(), req.mailNo(), req.trackingNo());
        applyFace(card, req.cardType(), req.imageCode(), req.imageUrl(), req.eqslTemplateId(), user, true);
        card.setNote(req.note());
        card.setQslVia(normalizeViaOrNull(req.qslVia()));
        card.setOperatorUserId(user.id());
        List<Long> qsoIds = resolveQsoIds(req);
        if (!qsoIds.isEmpty()) {
            List<Qso> qsos = qsoMapper.selectBatchIds(qsoIds);
            if (qsos.size() != qsoIds.size()) {
                throw new BizException(400, "关联的 QSO 不存在或不属于该日志簿");
            }
            String firstCall = null;
            for (Qso qso : qsos) {
                if (qso.getDeleted() != null && qso.getDeleted()) {
                    throw new BizException(400, "关联的 QSO 已删除");
                }
                if (!req.logbookId().equals(qso.getLogbookId())) {
                    throw new BizException(400, "关联的 QSO 不存在或不属于该日志簿");
                }
                if (!accessService.canManage(req.logbookId(), user)
                        && !user.id().equals(qso.getOperatorUserId())) {
                    throw BizException.forbidden("只能为自己录入的通联创建卡片");
                }
                String call = qso.getCallsign() == null ? "" : qso.getCallsign().toUpperCase(Locale.ROOT);
                if (firstCall == null) firstCall = call;
                else if (!firstCall.equals(call)) {
                    throw new BizException(400, "一张卡片只能关联同一对方呼号的多条 QSO");
                }
            }
            card.setQsoId(qsoIds.get(0));
            card.setContactCallsign(firstCall);
        } else {
            card.setContactCallsign(req.contactCallsign() == null ? null
                    : req.contactCallsign().trim().toUpperCase(Locale.ROOT));
        }
        cardMapper.insert(card);
        linkCardQso(card.getId(), qsoIds);
        syncQso(card);
        syncExchange(card.getLogbookId(), card.getContactCallsign(), user);
        auditService.log("QSL_CREATE", "qsl_card", card.getId(), card.getQslNo());
        enrichFaces(List.of(card));
        return card;
    }

    @Transactional
    public QslCard action(Long id, DomainDtos.QslActionRequest req, AuthUser user) {
        QslCard card = cardMapper.selectById(id);
        if (card == null) {
            throw BizException.notFound("QSL 卡片");
        }
        accessService.requireWrite(card.getLogbookId(), user);
        if (!accessService.canManage(card.getLogbookId(), user)
                && !user.id().equals(card.getOperatorUserId())) {
            throw BizException.forbidden("只能操作自己维护的卡片");
        }
        // 编辑时允许重新选择一张卡关联的多条 QSO。
        if (req.qsoIds() != null) {
            List<Long> ids = req.qsoIds().stream().filter(java.util.Objects::nonNull)
                    .distinct().toList();
            if (!ids.isEmpty()) {
                List<Qso> qsos = qsoMapper.selectBatchIds(ids);
                if (qsos.size() != ids.size()) {
                    throw new BizException(400, "关联的 QSO 不存在或不属于该日志簿");
                }
                String call = null;
                for (Qso qso : qsos) {
                    if ((qso.getDeleted() != null && qso.getDeleted())
                            || !card.getLogbookId().equals(qso.getLogbookId())) {
                        throw new BizException(400, "关联的 QSO 不存在或不属于该日志簿");
                    }
                    if (!accessService.canManage(card.getLogbookId(), user)
                            && !user.id().equals(qso.getOperatorUserId())) {
                        throw BizException.forbidden("只能关联自己录入的通联");
                    }
                    String c = qso.getCallsign() == null ? "" : qso.getCallsign().toUpperCase(Locale.ROOT);
                    if (call == null) call = c;
                    else if (!call.equals(c)) {
                        throw new BizException(400, "一张卡片只能关联同一对方呼号的多条 QSO");
                    }
                }
                card.setQsoId(ids.get(0));
                card.setContactCallsign(call);
            } else {
                card.setQsoId(null);
            }
            cardQsoMapper.delete(Wrappers.<QslCardQso>lambdaQuery().eq(QslCardQso::getCardId, id));
            linkCardQso(id, ids);
        }
        LocalDateTime now = Times.now();
        String direction = "IN".equalsIgnoreCase(card.getDirection()) ? "IN" : "OUT";

        if (req.status() != null && !req.status().isBlank()) {
            String status = req.status().toUpperCase(Locale.ROOT);
            assertTransition(direction, card.getStatus(), status);
            card.setStatus(status);
            switch (status) {
                case "SENT" -> {
                    if (card.getSentAt() == null) {
                        card.setSentAt(now);
                    }
                }
                case "RECEIVED" -> {
                    // 来卡本人签收即完成，只需一个收到时间
                    if (card.getReceivedAt() == null) {
                        card.setReceivedAt(now);
                    }
                    card.setSignedAt(null);
                    card.setSignedBy(null);
                }
                case "SIGNED" -> {
                    // 只有寄出卡能走到这里：对方签收。签收必然已寄出，补一个寄出时间
                    if (card.getSentAt() == null) {
                        card.setSentAt(now);
                    }
                    if (card.getSignedAt() == null) {
                        card.setSignedAt(now);
                    }
                }
                default -> {
                }
            }
        }
        if (req.mailWay() != null || req.mailNo() != null || req.trackingNo() != null) {
            applyMail(card,
                    req.mailWay() != null ? req.mailWay() : card.getMailWay(),
                    req.mailNo() != null ? req.mailNo() : card.getMailNo(),
                    req.trackingNo() != null ? req.trackingNo() : card.getTrackingNo());
        }
        boolean faceProvided = req.cardType() != null || req.imageCode() != null
                || req.imageUrl() != null || req.eqslTemplateId() != null;
        if (faceProvided) {
            applyFace(card, req.cardType(), req.imageCode(), req.imageUrl(), req.eqslTemplateId(), user, false);
        }
        if (req.qslVia() != null && !req.qslVia().isBlank()) {
            card.setQslVia(normalizeVia(req.qslVia()));
        }
        if (req.note() != null) {
            card.setNote(req.note());
        }
        // 签收人只对寄出卡有意义（记录对方是谁签收的）
        if (req.signedBy() != null && "OUT".equals(direction)) {
            card.setSignedBy(req.signedBy());
        }
        cardMapper.updateById(card);
        syncQso(card);
        syncExchange(card.getLogbookId(), card.getContactCallsign(), user);
        auditService.log("QSL_ACTION", "qsl_card", id, direction + " " + card.getStatus());
        enrichFaces(List.of(card));
        return card;
    }

    /**
     * 各方向允许的状态流转。
     *
     * <p><b>来卡与寄出卡的语义不同，不能混用一套状态</b>：</p>
     * <ul>
     *   <li><b>来卡（IN）</b>是别人寄给我的卡，本人收到即<b>由本人签收</b>，
     *       {@code RECEIVED} 就是终态，不存在再上一层"签收"；
     *       所以 IN 方向没有 {@code SIGNED}。</li>
     *   <li><b>寄出卡（OUT）</b>是我寄出去等对方收的卡，
     *       只有 OUT 方向有 {@code SIGNED}，含义是"对方已签收"，
     *       用来统计哪些寄出去的卡对方还没签收（SENT 且未 SIGNED）。</li>
     * </ul>
     */
    private static void assertTransition(String direction, String from, String to) {
        String cur = from == null ? ("IN".equals(direction) ? "EXPECTED" : "PENDING")
                : from.toUpperCase(Locale.ROOT);
        if (cur.equals(to)) {
            return;
        }
        if ("IN".equals(direction) && "SIGNED".equals(to)) {
            throw new BizException(400,
                    "来卡由本人签收，收到时直接记 RECEIVED；SIGNED 只用于寄出卡统计对方是否签收");
        }
        Set<String> allowedFrom;
        if ("IN".equals(direction)) {
            allowedFrom = switch (to) {
                case "REQUESTED" -> Set.of("EXPECTED");
                case "RECEIVED" -> Set.of("EXPECTED", "REQUESTED");
                case "CANCELLED" -> Set.of("EXPECTED", "REQUESTED");
                default -> null;
            };
        } else {
            allowedFrom = switch (to) {
                case "QUEUED" -> Set.of("PENDING");
                case "SENT" -> Set.of("PENDING", "QUEUED");
                case "SIGNED" -> Set.of("SENT");
                case "IGNORED" -> Set.of("PENDING");
                case "CANCELLED" -> Set.of("PENDING", "QUEUED");
                default -> null;
            };
        }
        if (allowedFrom == null) {
            throw new BizException(400, "不支持的状态：" + to);
        }
        if (!allowedFrom.contains(cur)) {
            throw new BizException(400, "状态不能从 " + cur + " 变为 " + to);
        }
    }

    private static String normalizeViaOrNull(String v) {
        return v == null || v.isBlank() ? null : normalizeVia(v);
    }

    private static String normalizeVia(String v) {
        String s = v.trim().toUpperCase(Locale.ROOT);
        return switch (s) {
            case "B", "BUREAU", "卡片局" -> "B";
            case "D", "DIRECT", "直邮" -> "D";
            case "H", "HAND", "面交" -> "H";
            case "E", "ELECTRONIC", "电子" -> "E";
            case "M", "MANAGER", "管理员" -> "M";
            default -> s.length() > 8 ? s.substring(0, 8) : s;
        };
    }

    /**
     * 批量操作：逐张走与单张相同的状态机与邮寄方式校验，单张失败不影响其余，
     * 返回成功数与错误明细（老版本批量发卡/收卡窗口的等价实现）。
     */
    @Transactional
    public Map<String, Object> bulk(DomainDtos.QslBulkRequest req, AuthUser user) {
        if (req == null || req.ids() == null || req.ids().isEmpty()) {
            throw new BizException(400, "请先选择要操作的卡片");
        }
        int updated = 0;
        List<String> errors = new ArrayList<>();
        for (Long id : req.ids()) {
            try {
                action(id, new DomainDtos.QslActionRequest(
                        req.status(), req.mailWay(), req.mailNo(), null,
                        req.imageCode(), null, null, null, null, null, null, null), user);
                updated++;
            } catch (BizException e) {
                errors.add("卡片 " + id + "：" + e.getMessage());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("updated", updated);
        out.put("failed", errors.size());
        out.put("errors", errors.stream().limit(10).toList());
        return out;
    }

    @Transactional
    public void delete(Long id, AuthUser user) {
        QslCard card = cardMapper.selectById(id);
        if (card == null) {
            return;
        }
        accessService.requireWrite(card.getLogbookId(), user);
        if (!accessService.canManage(card.getLogbookId(), user)
                && !user.id().equals(card.getOperatorUserId())) {
            throw BizException.forbidden("只能删除自己维护的卡片");
        }
        cardQsoMapper.delete(Wrappers.<QslCardQso>lambdaQuery().eq(QslCardQso::getCardId, id));
        cardMapper.deleteById(id);
        syncExchange(card.getLogbookId(), card.getContactCallsign(), user);
        auditService.log("QSL_DELETE", "qsl_card", id,
                card.getContactCallsign() + " " + card.getQslNo());
    }

    public PageResult<CardExchange> listExchange(Long logbookId, String keyword,
                                                 int page, int size, AuthUser user) {
        accessService.requireRead(logbookId, user);
        var w = Wrappers.<CardExchange>lambdaQuery().eq(CardExchange::getLogbookId, logbookId);
        if (accessService.OPERATOR.equals(accessService.role(logbookId, user))) {
            java.util.Set<String> own = new java.util.HashSet<>();
            qsoMapper.selectObjs(Wrappers.<Qso>lambdaQuery()
                            .select(Qso::getCallsign)
                            .eq(Qso::getLogbookId, logbookId)
                            .eq(Qso::getDeleted, false)
                            .eq(Qso::getOperatorUserId, user.id()))
                    .forEach(o -> own.add(String.valueOf(o).toUpperCase(Locale.ROOT)));
            cardMapper.selectList(Wrappers.<QslCard>lambdaQuery()
                            .select(QslCard::getContactCallsign)
                            .eq(QslCard::getLogbookId, logbookId)
                            .eq(QslCard::getOperatorUserId, user.id()))
                    .forEach(c -> { if (c.getContactCallsign() != null) own.add(c.getContactCallsign().toUpperCase(Locale.ROOT)); });
            if (own.isEmpty()) {
                return PageResult.of(List.of(), 0, Math.max(page, 1), Math.max(size, 1));
            }
            w.in(CardExchange::getCallsign, own);
        }
        if (keyword != null && !keyword.isBlank()) {
            w.like(CardExchange::getCallsign, keyword.trim().toUpperCase(Locale.ROOT));
        }
        Page<CardExchange> result = exchangeMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200)),
                w.orderByDesc(CardExchange::getUpdatedAt).orderByAsc(CardExchange::getCallsign));
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 收卡管理只统计纸卡/电子 QSL 卡片的 QSL_RCVD，不包含 LoTW。
     * LoTW 确认只写 lotw_rcvd / confirm_source，绝不写 qsl_rcvd*。
     */
    /**
     * 收卡管理：以 QSO 的 {@code qsl_rcvd*} 为数据源分页。
     * 发卡管理仍然走 {@code qsl_card} 的 OUT 记录。
     */
    public Map<String, Object> receivedPage(Long logbookId, String status, String keyword,
                                            int page, int size, AuthUser user) {
        accessService.requireRead(logbookId, user);
        Long operatorId = accessService.OPERATOR.equals(accessService.role(logbookId, user))
                ? user.id() : null;
        var w = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getDeleted, false);
        if (operatorId != null) {
            w.eq(Qso::getOperatorUserId, operatorId);
        }
        if (status != null && !status.isBlank()) {
            if ("RECEIVED".equalsIgnoreCase(status)) {
                w.eq(Qso::getQslRcvd, "Y");
            } else if ("PENDING".equalsIgnoreCase(status)) {
                w.ne(Qso::getQslRcvd, "Y");
            }
        }
        if (keyword != null && !keyword.isBlank()) {
            w.like(Qso::getCallsign, keyword.trim().toUpperCase(Locale.ROOT));
        }
        w.orderByDesc(Qso::getQsoTimeUtc).orderByDesc(Qso::getId);
        List<Qso> qsos = qsoMapper.selectList(w);

        // 无 QSO 来卡与 QSO 收卡合并后统一分页，避免每页都重复显示全部来卡。
        var cw = Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId)
                .eq(QslCard::getDirection, "IN")
                .isNull(QslCard::getQsoId);
        if (operatorId != null) {
            cw.eq(QslCard::getOperatorUserId, operatorId);
        }
        if (status != null && !status.isBlank()) {
            if ("RECEIVED".equalsIgnoreCase(status)) {
                cw.eq(QslCard::getStatus, "RECEIVED");
            } else if ("PENDING".equalsIgnoreCase(status)) {
                cw.ne(QslCard::getStatus, "RECEIVED");
            }
        }
        if (keyword != null && !keyword.isBlank()) {
            cw.like(QslCard::getContactCallsign, keyword.trim().toUpperCase(Locale.ROOT));
        }
        List<QslCard> cards = cardMapper.selectList(cw);

        List<Map<String, Object>> merged = new ArrayList<>();
        List<QsoDtos.QsoView> qsoViews = qsoService.toViews(qsos);
        for (QsoDtos.QsoView v : qsoViews) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", v.id());
            m.put("kind", "QSO");
            m.put("callsign", v.callsign());
            m.put("band", v.band());
            m.put("mode", v.mode());
            m.put("qsoTimeUtc", v.qsoTimeUtc());
            m.put("rstSent", v.rstSent());
            m.put("rstRecv", v.rstRecv());
            m.put("stationName", v.stationName());
            m.put("qslRcvd", v.qslRcvd());
            m.put("qslRcvdDate", v.qslRcvdDate());
            m.put("qslRcvdVia", v.qslRcvdVia());
            m.put("qslSent", v.qslSent());
            m.put("country", v.country());
            m.put("countryZh", v.countryZh());
            m.put("countryEn", v.countryEn());
            m.put("flagIso2", v.flagIso2());
            m.put("flag", v.flag());
            m.put("subdivision", v.subdivision());
            m.put("subdivisionEn", v.subdivisionEn());
            m.put("pfx", v.pfx());
            m.put("grid", v.grid());
            m.put("state", v.state());
            m.put("remark", v.remark());
            m.put("received", "Y".equalsIgnoreCase(v.qslRcvd()));
            m.put("_sort", v.qsoTimeUtc());
            merged.add(m);
        }
        for (QslCard c : cards) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("cardId", c.getId());
            m.put("kind", "CARD");
            m.put("unbound", true);
            m.put("callsign", c.getContactCallsign());
            m.put("band", null);
            m.put("mode", null);
            LocalDateTime t = c.getReceivedAt() != null ? c.getReceivedAt()
                    : c.getCreatedAt();
            m.put("qsoTimeUtc", t);
            m.put("qslRcvd", "Y");
            m.put("qslRcvdDate", t == null ? null : t.toLocalDate());
            m.put("qslRcvdVia", c.getQslVia());
            m.put("qslSent", null);
            // 无 QSO 来卡也按收件呼号补 DXCC / 地区，手机卡片上的呼号右侧同样能显示旗帜
            Map<String, Object> cardDxcc = qsoService.dxccFields(c.getContactCallsign());
            m.put("country", cardDxcc.get("country"));
            m.put("countryZh", cardDxcc.get("countryZh"));
            m.put("countryEn", cardDxcc.get("countryEn"));
            m.put("flag", cardDxcc.get("flag"));
            m.put("flagIso2", cardDxcc.get("flagIso2"));
            m.put("subdivision", cardDxcc.get("subdivision"));
            m.put("subdivisionEn", cardDxcc.get("subdivisionEn"));
            m.put("pfx", "");
            m.put("rstSent", null);
            m.put("rstRecv", null);
            m.put("stationName", null);
            m.put("grid", null);
            m.put("state", null);
            m.put("remark", c.getNote());
            m.put("contactCallsign", c.getContactCallsign());
            m.put("note", c.getNote());
            m.put("imageCode", c.getImageCode());
            m.put("imageUrl", c.getImageUrl());
            m.put("eqslTemplateId", c.getEqslTemplateId());
            m.put("received", true);
            m.put("_sort", t);
            merged.add(m);
        }
        merged.sort((a, b) -> {
            LocalDateTime at = (LocalDateTime) a.get("_sort");
            LocalDateTime bt = (LocalDateTime) b.get("_sort");
            if (at == null && bt == null) return 0;
            if (at == null) return 1;
            if (bt == null) return -1;
            return bt.compareTo(at);
        });
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 200);
        int from = Math.min((p - 1) * s, merged.size());
        int to = Math.min(from + s, merged.size());
        List<Map<String, Object>> rows = new ArrayList<>(merged.subList(from, to));
        rows.forEach(r -> r.remove("_sort"));

        long total = qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId).eq(Qso::getDeleted, false));
        long received = qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId).eq(Qso::getDeleted, false)
                .eq(Qso::getQslRcvd, "Y"));
        long unbound = cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId).eq(QslCard::getDirection, "IN")
                .isNull(QslCard::getQsoId));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", rows);
        out.put("total", merged.size());
        out.put("page", p);
        out.put("size", s);
        out.put("stats", Map.of("total", total, "received", received,
                "pending", Math.max(0, total - received), "unbound", unbound));
        return out;
    }

    /** 收卡管理：把来卡状态写回 QSO，并同步关联的 IN 卡（若存在）。 */
    @Transactional
    public Map<String, Object> updateReceived(Long qsoId, DomainDtos.QslReceivedRequest req, AuthUser user) {
        Qso qso = qsoMapper.selectById(qsoId);
        if (qso == null || Boolean.TRUE.equals(qso.getDeleted())) {
            throw new BizException(404, "通联不存在");
        }
        accessService.requireWrite(qso.getLogbookId(), user);
        if (!accessService.canManage(qso.getLogbookId(), user)
                && !user.id().equals(qso.getOperatorUserId())) {
            throw BizException.forbidden("只能操作自己录入的通联");
        }
        boolean received = Boolean.TRUE.equals(req.received());
        LocalDate date = received ? (req.date() != null ? req.date() : Times.today()) : null;
        // 收卡方式按实际填写；不根据发卡方式/寄出卡反推，收发卡互不关联。
        String via = normalizeViaOrNull(req.via());
        // 必须用 update wrapper 显式 set null：MyBatis-Plus updateById 默认忽略 null，
        // 否则撤销收到后 qsl_rcvd_date / qsl_rcvd_via 会留在库里。
        qsoMapper.update(null, Wrappers.<Qso>lambdaUpdate()
                .eq(Qso::getId, qsoId)
                .set(Qso::getQslRcvd, received ? "Y" : "N")
                .set(Qso::getQslRcvdDate, date)
                .set(Qso::getQslRcvdVia, received ? via : null));
        qso.setQslRcvd(received ? "Y" : "N");
        qso.setQslRcvdDate(date);
        qso.setQslRcvdVia(received ? via : null);

        List<QslCard> ins = cardMapper.selectList(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getQsoId, qsoId)
                .eq(QslCard::getDirection, "IN"));
        for (QslCard card : ins) {
            cardMapper.update(null, Wrappers.<QslCard>lambdaUpdate()
                    .eq(QslCard::getId, card.getId())
                    .set(QslCard::getStatus, received ? "RECEIVED" : "EXPECTED")
                    .set(QslCard::getReceivedAt, received ? Times.now() : null)
                    .set(QslCard::getQslVia, received ? via : card.getQslVia()));
        }
        // 收卡状态变化后必须重算往来账；即使没有 IN 卡，也要把 QSO 的收卡结果记进去。
        syncExchange(qso.getLogbookId(), qso.getCallsign(), user);
        auditService.log("QSL_RECEIVED_UPDATE", "qso", qsoId,
                qso.getCallsign() + " → " + (received ? "已收到" : "未收到"));
        return Map.of("qsoId", qsoId, "received", received,
                "date", qso.getQslRcvdDate() == null ? "" : qso.getQslRcvdDate().toString());
    }

    // ---------------- 邮寄方式 / 卡片图片 / 往来账 ----------------

    public static final String MAIL_ORDINARY = "CN_POST_ORDINARY";
    public static final String MAIL_REGISTERED = "CN_POST_REGISTERED";
    public static final String MAIL_BUREAU = "BUREAU";
    public static final String MAIL_COURIER = "COURIER";
    public static final String MAIL_DIRECT = "DIRECT";
    public static final String MAIL_ELECTRONIC = "ELECTRONIC";
    public static final String MAIL_HAND = "HAND";

    /**
     * 邮寄方式规范化：兼容老版本的 ADIF 单字母（B/D/E/M）、中文写法与新枚举。
     *
     * <p>老库的 {@code mail_way} 存的是「中国邮政平信」「中国邮政挂号信函」这类中文，
     * 之前被错误折叠成 B/D，这里一律转成可读的业务枚举，前端再显示中文。</p>
     */
    public static String normalizeMailWay(String raw) {
        if (raw == null || raw.isBlank()) {
            return MAIL_DIRECT;
        }
        String v = raw.trim().toUpperCase(Locale.ROOT);
        String cn = raw.trim();
        if (cn.contains("平信")) {
            return MAIL_ORDINARY;
        }
        if (cn.contains("挂号")) {
            return MAIL_REGISTERED;
        }
        if (cn.contains("快递") || v.contains("EMS") || v.contains("COURIER")) {
            return MAIL_COURIER;
        }
        if (cn.contains("卡片局") || cn.contains("管理局") || cn.contains(" bureau")) {
            return MAIL_BUREAU;
        }
        if (cn.contains("电子") || v.contains("EQSL")) {
            return MAIL_ELECTRONIC;
        }
        if (cn.contains("面交") || v.equals("HAND")) {
            return MAIL_HAND;
        }
        if (cn.contains("直邮") || v.equals("DIRECT") || v.equals("D")) {
            return MAIL_DIRECT;
        }
        return switch (v) {
            case "B", "BUREAU" -> MAIL_BUREAU;
            case "E", "ELECTRONIC" -> MAIL_ELECTRONIC;
            case "M", "MANAGER" -> MAIL_BUREAU;
            case "CN_POST_ORDINARY", "ORDINARY" -> MAIL_ORDINARY;
            case "CN_POST_REGISTERED", "REGISTERED" -> MAIL_REGISTERED;
            case "COURIER", "EXPRESS" -> MAIL_COURIER;
            case "HAND" -> MAIL_HAND;
            default -> MAIL_DIRECT;
        };
    }

    /**
     * 写入邮寄方式并校验单号：
     * 挂号信必须有邮件号；快递必须有运单号；平信/卡片局/电子/面交一律不填单号。
     */
    private void applyMail(QslCard card, String rawWay, String mailNo, String trackingNo) {
        // 只有直邮才需要邮寄方式；卡片局/电子/管理员/面交（走直邮）之外的场景允许为空
        if (rawWay == null || rawWay.isBlank()) {
            card.setMailWay(null);
            card.setMailNo(null);
            card.setTrackingNo(null);
            return;
        }
        String way = normalizeMailWay(rawWay);
        card.setMailWay(way);
        switch (way) {
            case MAIL_REGISTERED -> {
                if (!Texts.hasText(mailNo)) {
                    throw new BizException(400, "中国邮政挂号信必须填写邮件号（如 XA123456789CN）");
                }
                card.setMailNo(mailNo.trim());
                card.setTrackingNo(null);
            }
            case MAIL_COURIER -> {
                // 运单号与邮件号是同一个东西；统一存 mail_no，tracking_no 仅兼容旧数据
                String no = Texts.hasText(mailNo) ? mailNo.trim() : (trackingNo == null ? null : trackingNo.trim());
                if (!Texts.hasText(no)) {
                    throw new BizException(400, "其他快递形式必须填写运单号");
                }
                card.setMailNo(no);
                card.setTrackingNo(null);
            }
            default -> {
                // 平信没有单号；卡片局/电子/面交也不需要
                card.setMailNo(null);
                card.setTrackingNo(null);
            }
        }
    }

    /** 列表读取时按 imageCode 实时解析最新图片 URL；图片库改图后旧卡片也能立即看到新图。 */
    private void enrichImages(java.util.List<QslCard> cards) {
        if (cards == null || cards.isEmpty()) {
            return;
        }
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        for (QslCard c : cards) {
            if (Texts.hasText(c.getImageCode())) codes.add(c.getImageCode());
        }
        java.util.Map<String, xyz.mlxkj.gbqlog.domain.entity.QslImage> images = imageService.byCodes(codes);
        for (QslCard c : cards) {
            if (Texts.hasText(c.getImageCode())) {
                xyz.mlxkj.gbqlog.domain.entity.QslImage img = images.get(c.getImageCode());
                if (img != null && Texts.hasText(img.getImageUrl())) {
                    c.setImageUrl(img.getImageUrl());
                    c.setImageName(img.getName());
                }
            }
        }
    }

    /** 列表展示：实体卡有 imageCode；电子卡 imageCode 为空且有 imageUrl；无效数据标记缺失/失效。 */
    private void enrichFaces(List<QslCard> cards) {
        for (QslCard c : cards) {
            String issue = imageService.faceIssue(c.getImageUrl());
            c.setFaceIssue(issue);
            c.setFaceKind(Texts.hasText(c.getImageCode()) ? "PHYSICAL" : "ELECTRONIC");
            if (!Texts.hasText(c.getImageUrl())) {
                c.setFaceState("MISSING");
                c.setFaceIssue("卡面缺失");
            } else if (issue != null) {
                c.setFaceState("INVALID");
            } else {
                c.setFaceState("OK");
            }
        }
    }

    /**
     * 卡面统一入口：
     * 实体卡必须选择图片库 code 且图片有效；电子卡必须来自邮件模板背景图（或已有合法 URL）。
     * cardType 为空时按 imageCode/电子标识向后兼容推断。
     */
    private void applyFace(QslCard card, String cardType, String imageCode, String imageUrl,
                           Long templateId, AuthUser user, boolean creating) {
        String type = normalizeFaceType(cardType, card, imageCode, imageUrl, templateId);
        if ("ELECTRONIC".equals(type)) {
            applyElectronicFace(card, templateId, imageUrl, user, creating);
        } else {
            applyPhysicalFace(card, imageCode, creating);
        }
    }

    private String normalizeFaceType(String cardType, QslCard card, String imageCode,
                                     String imageUrl, Long templateId) {
        if (Texts.hasText(cardType)) {
            String t = cardType.trim().toUpperCase(Locale.ROOT);
            if ("PHYSICAL".equals(t) || "ELECTRONIC".equals(t)) return t;
            throw new BizException(400, "卡片来源只能是 PHYSICAL（实体卡）或 ELECTRONIC（电子卡）");
        }
        if (Texts.hasText(imageCode)) return "PHYSICAL";
        if (templateId != null || Texts.hasText(imageUrl)
                || "E".equalsIgnoreCase(card.getQslVia())
                || (card.getNote() != null && card.getNote().contains("电子 QSL"))) {
            return "ELECTRONIC";
        }
        return "PHYSICAL";
    }

    private void applyPhysicalFace(QslCard card, String imageCode, boolean creating) {
        if (!Texts.hasText(imageCode)) {
            throw new BizException(400, "实体卡必须选择卡片图片库中的卡面（imageCode 不能为空）");
        }
        QslImage img = imageService.byCode(imageCode);
        if (img == null) {
            throw new BizException(400, "卡片图片编号 " + imageCode + " 不存在");
        }
        if (!Texts.hasText(img.getImageUrl())) {
            throw new BizException(400, "卡面 " + img.getCode() + " 没有图片，请先重新上传");
        }
        imageService.validateUrlForWrite(img.getImageUrl());
        card.setImageCode(img.getCode());
        card.setImageUrl(img.getImageUrl());
        card.setEqslTemplateId(null);
    }

    private void applyElectronicFace(QslCard card, Long templateId, String imageUrl,
                                     AuthUser user, boolean creating) {
        if (templateId != null) {
            EqslTemplate t = templateMapper.selectById(templateId);
            if (t == null) throw BizException.notFound("电子 QSL 图片模板");
            if (!user.isAdmin() && t.getOwnerUserId() != null && !t.getOwnerUserId().equals(user.id())) {
                throw BizException.forbidden("不能使用其他账号的电子 QSL 模板");
            }
            if (!Texts.hasText(t.getBackgroundUrl())) {
                throw new BizException(400, "所选电子 QSL 模板未设置背景图，请先到「电子 QSL → 图片模板」上传背景照片");
            }
            imageService.validateUrlForWrite(t.getBackgroundUrl());
            card.setImageCode(null);
            card.setImageUrl(t.getBackgroundUrl().trim());
            card.setEqslTemplateId(t.getId());
            return;
        }
        if (Texts.hasText(imageUrl)) {
            imageService.validateUrlForWrite(imageUrl);
            card.setImageCode(null);
            card.setImageUrl(imageUrl.trim());
            if (card.getEqslTemplateId() == null) {
                EqslTemplate t = templateMapper.selectOne(Wrappers.<EqslTemplate>lambdaQuery()
                        .eq(EqslTemplate::getBackgroundUrl, imageUrl.trim()).last("LIMIT 1"));
                if (t != null) card.setEqslTemplateId(t.getId());
            }
            return;
        }
        if (!creating && Texts.hasText(card.getImageUrl())) {
            imageService.validateUrlForWrite(card.getImageUrl());
            card.setImageCode(null);
            return;
        }
        throw new BizException(400, "电子卡需要邮件模板背景图，请先到「电子 QSL → 图片模板」上传背景照片");
    }

    /** 卡面巡检清单：卡面缺失或失效（按可读日志簿范围）。 */
    public List<Map<String, Object>> faceIssues(AuthUser user) {
        List<QslCard> all = cardMapper.selectList(Wrappers.<QslCard>lambdaQuery().orderByDesc(QslCard::getId));
        List<QslCard> readable = new ArrayList<>();
        for (QslCard c : all) {
            if (c.getLogbookId() != null && accessService.canRead(c.getLogbookId(), user)) readable.add(c);
        }
        enrichImages(readable);
        enrichFaces(readable);
        List<Map<String, Object>> out = new ArrayList<>();
        for (QslCard c : readable) {
            if ("OK".equals(c.getFaceState())) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.getId());
            row.put("qslNo", c.getQslNo());
            row.put("contactCallsign", c.getContactCallsign());
            row.put("direction", c.getDirection());
            row.put("status", c.getStatus());
            row.put("mailWay", c.getMailWay());
            row.put("qslVia", c.getQslVia());
            row.put("note", c.getNote());
            row.put("imageCode", c.getImageCode());
            row.put("imageName", c.getImageName());
            row.put("imageUrl", c.getImageUrl());
            row.put("eqslTemplateId", c.getEqslTemplateId());
            row.put("faceKind", c.getFaceKind());
            row.put("faceState", c.getFaceState());
            row.put("faceIssue", c.getFaceIssue());
            row.put("qsoId", c.getQsoId());
            Qso q = c.getQsoId() == null ? null : qsoMapper.selectById(c.getQsoId());
            row.put("stationCallsign", q == null ? null : q.getStationCallsign());
            Station st = q == null || q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
            row.put("stationName", st == null ? null : st.getName());
            out.add(row);
        }
        return out;
    }

    /** 逐条补卡面：实体卡用图片库 code；电子卡用模板背景图；写库前校验并审计。 */
    @Transactional
    public QslCard repairFace(Long id, DomainDtos.QslFaceRequest req, AuthUser user) {
        QslCard card = cardMapper.selectById(id);
        if (card == null) throw BizException.notFound("QSL 卡片");
        accessService.requireWrite(card.getLogbookId(), user);
        if (!accessService.canManage(card.getLogbookId(), user)
                && !user.id().equals(card.getOperatorUserId())) {
            throw BizException.forbidden("只能修复自己维护的卡片");
        }
        if (req == null) throw new BizException(400, "缺少卡面参数");
        String before = (card.getImageCode() == null ? "-" : card.getImageCode()) + "|" + card.getImageUrl();
        applyFace(card, req.cardType(), req.imageCode(), req.imageUrl(), req.eqslTemplateId(), user, false);
        cardMapper.updateById(card);
        enrichFaces(List.of(card));
        auditService.log("QSL_FACE_REPAIR", "qsl_card", id,
                "卡号=" + card.getQslNo() + "；原卡面=" + before + "；新卡面=" + card.getImageCode() + "|" + card.getImageUrl());
        return card;
    }

    /** 重新上传卡面：物理卡更新同行图片库/新建编号；电子卡直接写上传后的本站 URL。 */
    @Transactional
    public QslCard uploadFace(Long id, org.springframework.web.multipart.MultipartFile file, AuthUser user) {
        QslCard card = cardMapper.selectById(id);
        if (card == null) throw BizException.notFound("QSL 卡片");
        accessService.requireWrite(card.getLogbookId(), user);
        if (!accessService.canManage(card.getLogbookId(), user)
                && !user.id().equals(card.getOperatorUserId())) {
            throw BizException.forbidden("只能修复自己维护的卡片");
        }
        String url = imageService.saveUpload(file);
        boolean electronic = !Texts.hasText(card.getImageCode())
                && ("E".equalsIgnoreCase(card.getQslVia()) || (card.getNote() != null && card.getNote().contains("电子 QSL")));
        if (electronic) {
            card.setImageCode(null);
            card.setImageUrl(url);
        } else {
            String code = card.getImageCode();
            if (Texts.hasText(code)) {
                if (imageService.byCode(code) == null) imageService.createWithCode(code, code, url, "补图上传");
                else imageService.updateImageUrlByCode(code, url);
            } else {
                QslImage img = imageService.createAuto(url);
                code = img.getCode();
            }
            card.setImageCode(code);
            card.setImageUrl(url);
            card.setEqslTemplateId(null);
        }
        cardMapper.updateById(card);
        enrichFaces(List.of(card));
        auditService.log("QSL_FACE_REPAIR", "qsl_card", id,
                "重新上传卡面：卡号=" + card.getQslNo() + "，imageCode=" + card.getImageCode());
        return card;
    }

    /** 管理员手动触发遗留外链迁移。 */
    public Map<String, Object> migrateLegacyFaces(AuthUser user) {
        if (user == null || !user.isAdmin()) throw BizException.forbidden("仅管理员可迁移 QSL 遗留外链");
        Map<String, Object> r = imageService.migrateLegacyExternalImages();
        auditService.log("QSL_FACE_MIGRATE", "qsl", null, "遗留外链迁移：" + r);
        return r;
    }

    /**
     * 自动维护「收发往来账」：不再让用户手填，按该呼号下的卡片状态实时重算。
     *
     * <p>口径沿用老版本 card 表：receive=是否收到过来卡（有 RECEIVED 来卡），
     * send=是否寄出过（有 SENT/SIGNED 寄出卡），cardCount=累计收到的来卡张数。</p>
     */
    private void syncExchange(Long logbookId, String callsign, AuthUser user) {
        if (logbookId == null || callsign == null || callsign.isBlank()) {
            return;
        }
        String call = callsign.trim().toUpperCase(Locale.ROOT);
        boolean scoped = user != null && !accessService.canManage(logbookId, user);
        var cardQuery = Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getLogbookId, logbookId)
                .eq(QslCard::getContactCallsign, call);
        var qsoReceivedQuery = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getCallsign, call)
                .eq(Qso::getDeleted, false)
                .eq(Qso::getQslRcvd, "Y");
        var qsoSentQuery = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getCallsign, call)
                .eq(Qso::getDeleted, false)
                .eq(Qso::getQslSent, "Y");
        if (scoped) {
            cardQuery.eq(QslCard::getOperatorUserId, user.id());
            qsoReceivedQuery.eq(Qso::getOperatorUserId, user.id());
            qsoSentQuery.eq(Qso::getOperatorUserId, user.id());
        }
        List<QslCard> cards = cardMapper.selectList(cardQuery);
        // 收卡管理直接写 QSO 的 qsl_rcvd，不一定有 IN 卡；往来账必须同时认 QSO。
        long qsoReceived = qsoMapper.selectCount(qsoReceivedQuery);
        long qsoSent = qsoMapper.selectCount(qsoSentQuery);
        CardExchange row = exchangeMapper.selectOne(Wrappers.<CardExchange>lambdaQuery()
                .eq(CardExchange::getLogbookId, logbookId)
                .eq(CardExchange::getCallsign, call));
        if (cards.isEmpty() && qsoReceived == 0 && qsoSent == 0) {
            if (row != null) {
                exchangeMapper.deleteById(row.getId());
            }
            return;
        }
        boolean received = qsoReceived > 0;
        boolean sent = qsoSent > 0;
        int cardReceived = 0;
        for (QslCard c : cards) {
            boolean in = "IN".equalsIgnoreCase(c.getDirection());
            String st = c.getStatus() == null ? "" : c.getStatus().toUpperCase(Locale.ROOT);
            if (in && "RECEIVED".equals(st)) {
                received = true;
                cardReceived++;
            }
            if (!in && ("SENT".equals(st) || "SIGNED".equals(st))) {
                sent = true;
            }
        }
        int count = Math.max((int) qsoReceived, cardReceived);
        if (row == null) {
            row = new CardExchange();
            row.setLogbookId(logbookId);
            row.setCallsign(call);
            row.setReceive(received ? "Y" : "N");
            row.setSend(sent ? "Y" : "N");
            row.setCardCount(count);
            exchangeMapper.insert(row);
        } else {
            row.setReceive(received ? "Y" : "N");
            row.setSend(sent ? "Y" : "N");
            row.setCardCount(count);
            exchangeMapper.updateById(row);
        }
    }

    /**
     * 把卡片状态回写到 QSO 的 ADIF 字段，保证「卡片视图」和「QSO 视图」不打架。
     * ADIF QSL_SENT / QSL_RCVD 取值：Y 已发/已收, N 未, R 已请求, Q 已排队, I 忽略。
     */
    /** 一张卡可关联多条 QSO：卡状态变化时同步所有关联 QSO。 */
    private void syncQso(QslCard card) {
        for (Long qsoId : qsoIdsOf(card)) {
            Qso qso = qsoMapper.selectById(qsoId);
            if (qso != null) {
                applyCardToQso(qso, card);
            }
        }
    }

    private void applyCardToQso(Qso qso, QslCard card) {
        String status = card.getStatus() == null ? "" : card.getStatus().toUpperCase(Locale.ROOT);
        // 面交在 ADIF 没有独立值，QSO 侧按 Direct(D) 记录；QSL 卡本身仍保留 H
        String via = "H".equalsIgnoreCase(card.getQslVia()) ? "D" : card.getQslVia();
        boolean inbound = "IN".equalsIgnoreCase(card.getDirection());

        if (inbound) {
            switch (status) {
                // 来卡：本人签收即 RECEIVED，没有 SIGNED 这一层
                case "RECEIVED" -> {
                    qso.setQslRcvd("Y");
                    if (qso.getQslRcvdDate() == null) {
                        qso.setQslRcvdDate(Times.today());
                    }
                    if (via != null) {
                        qso.setQslRcvdVia(via);
                    }
                }
                case "REQUESTED" -> qso.setQslRcvd("R");
                case "CANCELLED" -> qso.setQslRcvd("N");
                default -> {
                }
            }
        } else {
            switch (status) {
                case "SENT", "SIGNED" -> {
                    qso.setQslSent("Y");
                    if (qso.getQslSentDate() == null) {
                        qso.setQslSentDate(Times.today());
                    }
                    if (via != null) {
                        qso.setQslSentVia(via);
                    }
                }
                case "QUEUED" -> qso.setQslSent("Q");
                case "IGNORED" -> qso.setQslSent("I");
                case "CANCELLED" -> qso.setQslSent("N");
                default -> {
                }
            }
            // 「对方已签收」只对寄出卡成立：这时才给 QSO 打签收时间，
            // 全盘统计的 signed 就是这个口径（寄出卡的签收率）
            if ("SIGNED".equals(status) && qso.getSignedAt() == null) {
                qso.setSignedAt(card.getSignedAt() != null ? card.getSignedAt() : Times.now());
            }
        }
        qsoMapper.updateById(qso);
    }

    /** 兼容旧单 qso_id 与新的多对多关联。 */
    public List<Long> qsoIdsOf(QslCard card) {
        if (card == null || card.getId() == null) {
            return card != null && card.getQsoId() != null ? List.of(card.getQsoId()) : List.of();
        }
        List<QslCardQso> links = cardQsoMapper.selectList(Wrappers.<QslCardQso>lambdaQuery()
                .eq(QslCardQso::getCardId, card.getId()).orderByAsc(QslCardQso::getQsoId));
        if (!links.isEmpty()) {
            return links.stream().map(QslCardQso::getQsoId).toList();
        }
        return card.getQsoId() == null ? List.of() : List.of(card.getQsoId());
    }

    private List<Long> resolveQsoIds(DomainDtos.QslRequest req) {
        java.util.LinkedHashSet<Long> ids = new java.util.LinkedHashSet<>();
        if (req.qsoIds() != null) {
            req.qsoIds().stream().filter(java.util.Objects::nonNull).forEach(ids::add);
        }
        if (ids.isEmpty() && req.qsoId() != null) ids.add(req.qsoId());
        return new ArrayList<>(ids);
    }

    private void linkCardQso(Long cardId, List<Long> qsoIds) {
        for (Long qsoId : qsoIds) {
            QslCardQso link = new QslCardQso();
            link.setCardId(cardId);
            link.setQsoId(qsoId);
            cardQsoMapper.insert(link);
        }
    }

    /** 整页批量补齐卡片关联的 QSO（一次 IN 查询，避免逐条卡片查库）。 */
    private void enrichQsoLinks(List<QslCard> cards) {
        if (cards == null || cards.isEmpty()) return;
        List<Long> cardIds = cards.stream().map(QslCard::getId).filter(java.util.Objects::nonNull).toList();
        Map<Long, List<Long>> linksByCard = new java.util.HashMap<>();
        if (!cardIds.isEmpty()) {
            List<QslCardQso> links = cardQsoMapper.selectList(Wrappers.<QslCardQso>lambdaQuery()
                    .in(QslCardQso::getCardId, cardIds).orderByAsc(QslCardQso::getQsoId));
            for (QslCardQso link : links) {
                linksByCard.computeIfAbsent(link.getCardId(), k -> new ArrayList<>()).add(link.getQsoId());
            }
        }
        for (QslCard card : cards) {
            List<Long> ids = linksByCard.get(card.getId());
            if (ids == null || ids.isEmpty()) {
                ids = card.getQsoId() == null ? List.of() : List.of(card.getQsoId());
            } else {
                ids = new ArrayList<>(ids);
            }
            card.setQsoIds(ids);
            card.setQsoCount(ids.size());
        }
    }

    /** 列表按 QSO 日志风格展示：批量带出每张卡片首条关联 QSO 的完整视图（一次查询，避免 N+1）。 */
    private void enrichQsoSummary(List<QslCard> cards) {
        if (cards == null || cards.isEmpty()) return;
        List<Long> firstQsoIds = new ArrayList<>();
        for (QslCard c : cards) {
            Long id = c.getQsoIds() != null && !c.getQsoIds().isEmpty() ? c.getQsoIds().get(0) : c.getQsoId();
            if (id != null) firstQsoIds.add(id);
        }
        if (!firstQsoIds.isEmpty()) {
            List<Qso> qsos = qsoMapper.selectBatchIds(firstQsoIds.stream().distinct().toList());
            Map<Long, QsoDtos.QsoView> byId = new LinkedHashMap<>();
            for (QsoDtos.QsoView v : qsoService.toViews(qsos)) {
                if (v.id() != null) byId.put(v.id(), v);
            }
            for (QslCard c : cards) {
                Long id = c.getQsoIds() != null && !c.getQsoIds().isEmpty() ? c.getQsoIds().get(0) : c.getQsoId();
                if (id != null) c.setQso(byId.get(id));
            }
        }
        for (QslCard c : cards) {
            if (c.getQso() == null && c.getContactCallsign() != null && !c.getContactCallsign().isBlank()) {
                Map<String, Object> dx = qsoService.dxccFields(c.getContactCallsign());
                c.setContactCountry(strOf(dx.get("country")));
                c.setContactCountryZh(strOf(dx.get("countryZh")));
                c.setContactCountryEn(strOf(dx.get("countryEn")));
                c.setContactFlag(strOf(dx.get("flag")));
                c.setContactFlagIso2(strOf(dx.get("flagIso2")));
                c.setContactSubdivision(strOf(dx.get("subdivision")));
                c.setContactSubdivisionEn(strOf(dx.get("subdivisionEn")));
            }
        }
    }

    private String strOf(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String generateNo() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String no = "Q" + Long.toString(System.currentTimeMillis(), 36).toUpperCase(Locale.ROOT)
                    + String.format("%03d", RANDOM.nextInt(1000));
            if (cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery().eq(QslCard::getQslNo, no)) == 0) {
                return no;
            }
        }
        throw new BizException(500, "卡片编号生成失败，请重试");
    }
}
