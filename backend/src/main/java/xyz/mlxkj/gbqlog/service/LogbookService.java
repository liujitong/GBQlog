package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.LogbookOperator;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookOperatorMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;
import xyz.mlxkj.gbqlog.util.Texts;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class LogbookService {

    private final LogbookMapper logbookMapper;
    private final LogbookOperatorMapper operatorMapper;
    private final StationMapper stationMapper;
    private final AppUserMapper userMapper;
    private final CallsignMapper callsignMapper;
    private final QsoMapper qsoMapper;
    private final xyz.mlxkj.gbqlog.mapper.QslCardMapper qslCardMapper;
    private final AccessService accessService;
    private final AuditService auditService;
    private final AppProperties props;

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();
    private static final char[] SLUG_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789".toCharArray();

    /** 短链后缀，避免按 id 顺序被人遍历 */
    private static String slugSuffix() {
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            sb.append(SLUG_ALPHABET[RANDOM.nextInt(SLUG_ALPHABET.length)]);
        }
        return sb.toString();
    }

    public List<Map<String, Object>> listMine(AuthUser user) {
        List<Logbook> logbooks = user.isAdmin()
                ? logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery().orderByAsc(Logbook::getId))
                : logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                        .inSql(Logbook::getId, "SELECT logbook_id FROM logbook_operator WHERE user_id = " + user.id()
                                + (user.isVisitor() ? " AND role = 'VIEWER'" : ""))
                        .orderByAsc(Logbook::getId));
        if (logbooks.isEmpty()) {
            return List.of();
        }
        List<Long> stationIds = logbooks.stream().map(Logbook::getStationId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Station> stations = stationIds.isEmpty() ? Map.of()
                : stationMapper.selectBatchIds(stationIds).stream()
                        .collect(Collectors.toMap(Station::getId, Function.identity()));
        // 一个执照呼号一本：列表里要能看出这本簿下挂了多少个台站
        Map<String, Long> stationCounts = stationCounts(
                logbooks.stream().map(Logbook::getCallsign).filter(Objects::nonNull).distinct().toList());
        Map<Long, Integer> memberCounts = memberCounts(logbooks.stream().map(Logbook::getId).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Logbook lb : logbooks) {
            Station st = stations.get(lb.getStationId());
            Map<String, Object> m = new HashMap<>();
            m.put("id", lb.getId());
            m.put("callsign", lb.getCallsign());
            m.put("name", lb.getName());
            m.put("description", lb.getDescription());
            m.put("visibility", lb.getVisibility());
            m.put("stationId", lb.getStationId());
            m.put("stationCallsign", st == null ? null : st.getCallsign());
            m.put("stationCount", stationCounts.getOrDefault(lb.getCallsign(), 0L));
            m.put("qsoCount", accessService.canManage(lb.getId(), user)
                    ? lb.getQsoCount()
                    : qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                            .eq(Qso::getLogbookId, lb.getId())
                            .eq(Qso::getOperatorUserId, user.id())));
            // 公开链接必须由后端按 gbqlog.public-base-url 拼好：前端不再用 location.origin 兜底
            m.put("publicUrl", publicUrl(lb));
            // 成员数：管理端据此一眼看出「有数据的孤儿簿」（0 个成员 = 谁都看不见）
            m.put("operatorCount", memberCounts.getOrDefault(lb.getId(), 0));
            m.put("role", accessService.role(lb.getId(), user));
            m.put("createdAt", lb.getCreatedAt());
            out.add(m);
        }
        return out;
    }

    /**
     * 公开日志页的完整地址。
     *
     * <p>用配置里的 {@code gbqlog.public-base-url} 拼，而不是让前端拿
     * {@code location.origin} —— 容器/内网部署下前端拼出来是 localhost。
     * 老数据没有短链时按 V11 的约定退回 {@code lb<id>}。</p>
     */
    public String publicUrl(Logbook lb) {
        if (lb == null) {
            return null;
        }
        String slug = Texts.hasText(lb.getPublicSlug()) ? lb.getPublicSlug() : "lb" + lb.getId();
        String base = props.getPublicBaseUrl() == null ? "" : props.getPublicBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/public/log/" + slug;
    }

    /** 每个执照呼号下挂了多少台站（列表展示用，一次查询）。 */
    private Map<String, Long> stationCounts(List<String> callsigns) {
        Map<String, Long> counts = new HashMap<>();
        if (callsigns.isEmpty()) {
            return counts;
        }
        List<Station> rows = stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .in(Station::getBaseCallsign, callsigns));
        for (Station st : rows) {
            String base = baseCallsignOf(st);
            if (base != null) {
                counts.merge(base, 1L, Long::sum);
            }
        }
        return counts;
    }

    /** 一批日志簿的成员数（一次查询，避免列表里 N+1）。 */
    private Map<Long, Integer> memberCounts(List<Long> logbookIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (logbookIds == null || logbookIds.isEmpty()) {
            return counts;
        }
        List<LogbookOperator> rows = operatorMapper.selectList(Wrappers.<LogbookOperator>lambdaQuery()
                .select(LogbookOperator::getLogbookId)
                .in(LogbookOperator::getLogbookId, logbookIds));
        for (LogbookOperator row : rows) {
            counts.merge(row.getLogbookId(), 1, Integer::sum);
        }
        return counts;
    }

    public Map<String, Object> detail(Long id, AuthUser user) {
        Logbook lb = require(id);
        accessService.requireRead(id, user);
        Station st = stationMapper.selectById(lb.getStationId());
        AppUser creator = userMapper.selectById(lb.getCreatedBy());
        Map<String, Object> m = new HashMap<>();
        m.put("id", lb.getId());
        m.put("callsign", lb.getCallsign());
        m.put("name", lb.getName());
        m.put("description", lb.getDescription());
        m.put("visibility", lb.getVisibility());
        m.put("stationId", lb.getStationId());
        m.put("station", st);
        List<Station> stationList = Texts.hasText(lb.getCallsign())
                ? stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                        .eq(Station::getBaseCallsign, lb.getCallsign()).orderByAsc(Station::getId))
                : List.of();
        m.put("stations", stationList);
        m.put("stationCount", stationList.size());
        m.put("qsoCount", accessService.canManage(id, user)
                ? lb.getQsoCount()
                : qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                        .eq(Qso::getLogbookId, id)
                        .eq(Qso::getOperatorUserId, user.id())));
        m.put("creator", creator == null ? null : creator.getNickname());
        m.put("role", accessService.role(id, user));
        m.put("members", accessService.canManage(id, user) ? members(id, user) : List.of());
        m.put("createdAt", lb.getCreatedAt());
        return m;
    }

    @Transactional
    public Logbook create(DomainDtos.LogbookRequest req, AuthUser user) {
        if (!user.isAdmin()) {
            throw BizException.forbidden("只有全局管理员可以新建呼号日志簿");
        }
        // 日志簿是「执照呼号」的管理单位：一个呼号一本。
        // 建簿时必须能确定呼号——优先用请求里的台站，否则用账号下第一个台站。
        Station station;
        if (req.stationId() != null) {
            station = stationMapper.selectById(req.stationId());
            if (station == null) {
                throw BizException.notFound("台站");
            }
        } else {
            station = firstStationOf(user);
            if (station == null) {
                throw new BizException(400, "请先添加台站（台站属于某个执照呼号），再建日志簿");
            }
        }
        if (!user.isAdmin() && !user.id().equals(station.getOwnerUserId())) {
            throw BizException.forbidden("只能在自己的台站下创建日志簿");
        }
        String callsign = baseCallsignOf(station);
        if (!Texts.hasText(callsign)) {
            throw new BizException(400, "台站缺少执照呼号，无法确定日志簿归属");
        }
        Logbook clash = logbookMapper.selectOne(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getCallsign, callsign).last("LIMIT 1"));
        if (clash != null) {
            throw new BizException(400, "呼号 " + callsign + " 已有日志簿「" + clash.getName()
                    + "」，同一执照只建一本，新增台站请到「台站与资源」里加");
        }
        Logbook lb = new Logbook();
        // station_id 只是「代表台站」，方便老界面有值可读；归属由 callsign 决定
        lb.setStationId(station.getId());
        lb.setCallsign(callsign);
        lb.setName(Texts.hasText(req.name()) ? Texts.trimTo(req.name(), 64) : callsign);
        lb.setDescription(Texts.hasText(req.description()) ? Texts.trimTo(req.description(), 255) : null);
        lb.setVisibility(req.visibility() == null ? "PRIVATE" : req.visibility().toUpperCase(Locale.ROOT));
        lb.setCreatedBy(user.id());
        lb.setQsoCount(0);
        logbookMapper.insert(lb);
        lb.setPublicSlug("lb" + lb.getId() + slugSuffix());
        logbookMapper.updateById(lb);

        LogbookOperator owner = new LogbookOperator();
        owner.setLogbookId(lb.getId());
        owner.setUserId(user.id());
        owner.setRole(AccessService.SUPER_ADMIN);
        operatorMapper.insert(owner);

        auditService.log("LOGBOOK_CREATE", "logbook", lb.getId(), lb.getName());
        return lb;
    }

    /** 该账号 id 最小的台站；没有则返回 {@code null}（新建日志簿时用来兜底）。 */
    private Station firstStationOf(AuthUser user) {
        return stationMapper.selectOne(Wrappers.<Station>lambdaQuery()
                .eq(Station::getOwnerUserId, user.id())
                .orderByAsc(Station::getId)
                .last("LIMIT 1"));
    }

    /** 该账号下第一个还没有日志簿的台站；一个都没有说明所有台站都建过簿了。 */
    private Station firstStationWithoutLogbook(AuthUser user) {
        List<Station> stations = stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .eq(Station::getOwnerUserId, user.id())
                .orderByAsc(Station::getId));
        for (Station st : stations) {
            Long n = logbookMapper.selectCount(Wrappers.<Logbook>lambdaQuery()
                    .eq(Logbook::getStationId, st.getId()));
            if (n == null || n == 0) {
                return st;
            }
        }
        return null;
    }

    /**
     * 台站的执照呼号本体。
     *
     * <p>正常情况直接读 {@code base_callsign}；老数据还没跑过拆分时，
     * 从完整呼号里剥掉 {@code /5} 这类后缀。</p>
     */
    public static String baseCallsignOf(Station station) {
        if (station == null) {
            return null;
        }
        return Texts.hasText(station.getBaseCallsign())
                ? Texts.upper(station.getBaseCallsign())
                : Texts.baseCallsign(station.getCallsign());
    }

    /**
     * 建台站后给它建一本日志簿：以 {@code station_id} 为准，有就返回，没有就建。
     *
     * <p>这是「一个台站一本」的落点：同一呼号在不同地点操作时，网格 / CQ / ITU /
     * IOTA / 州这些台站元数据各不相同，只有按台站分簿，LoTW 签名才能取到
     * 每条 QSO 真正使用的那台设备的信息。</p>
     *
     * <p>顺带自愈：复用到的那本若**一个成员都没有**（交付脚本 / 整库 SQL 直插
     * 会造成这种「孤儿簿」），补一个 OWNER，否则建台的人也进不去。</p>
     */
    @Transactional
    public Logbook ensureForStation(Station station, AuthUser user) {
        if (station == null || station.getId() == null) {
            return null;
        }
        // 一个执照呼号一本：同一呼号的 /5、/P、不同 QTH 都往这一本里记，
        // 台站只决定 QSO 的 station_id / 网格 / 分区，不再各自建簿。
        String callsign = baseCallsignOf(station);
        if (!Texts.hasText(callsign)) {
            return null;
        }
        Logbook exist = logbookMapper.selectOne(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getCallsign, callsign).last("LIMIT 1"));
        if (exist != null) {
            boolean changed = false;
            if (!callsign.equals(exist.getCallsign())) {
                exist.setCallsign(callsign);
                changed = true;
            }
            if (!Texts.hasText(exist.getName())) {
                exist.setName(callsign);
                changed = true;
            }
            if (exist.getStationId() == null) {
                exist.setStationId(station.getId());
                changed = true;
            }
            if (changed) {
                logbookMapper.updateById(exist);
            }
            healOwnership(exist, ownerOfStation(station, user));
            return exist;
        }
        Logbook lb = new Logbook();
        lb.setStationId(station.getId());
        lb.setCallsign(callsign);
        lb.setName(callsign);
        lb.setDescription(null);
        lb.setVisibility("PRIVATE");
        lb.setCreatedBy(ownerOfStation(station, user));
        lb.setQsoCount(0);
        logbookMapper.insert(lb);
        lb.setPublicSlug("lb" + lb.getId() + slugSuffix());
        logbookMapper.updateById(lb);
        healOwnership(lb, lb.getCreatedBy());
        auditService.log("LOGBOOK_CREATE", "logbook", lb.getId(), lb.getName() + "（按执照呼号自动建立）");
        return lb;
    }

    /**
     * 旧调用点沿用「按呼号归一本」的名字，内部统一按台站定位。
     *
     * <p>保留它只为别的服务不用跟着改签名；语义已经是 {@link #ensureForStation}。</p>
     */
    @Transactional
    public Logbook ensureForCallsign(Station station, AuthUser user) {
        return ensureForStation(station, user);
    }

    /** 簿的归属账号：台站所有者优先（管理员替别人建台站时不该变成所有者），否则用操作者。 */
    private Long ownerOfStation(Station station, AuthUser user) {
        return station.getOwnerUserId() != null ? station.getOwnerUserId() : user.id();
    }

    /**
     * 当前账号可写的全部日志簿（系统管理员=全部）。
     *
     * <p>LoTW 上传是账号级操作：一次覆盖这个人所有能写的簿，不再要求先选一本。
     * 操作员/VIEWER 不在范围内——不能让非超级管理员借证书上传整本日志。</p>
     */
    public List<Long> writableLogbookIds(AuthUser user) {
        if (user == null) {
            return List.of();
        }
        if (user.isAdmin()) {
            return logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery().select(Logbook::getId))
                    .stream().map(Logbook::getId).toList();
        }
        List<LogbookOperator> rows = operatorMapper.selectList(Wrappers.<LogbookOperator>lambdaQuery()
                .select(LogbookOperator::getLogbookId, LogbookOperator::getRole)
                .eq(LogbookOperator::getUserId, user.id())
                .in(LogbookOperator::getRole, AccessService.SUPER_ADMIN, AccessService.OPERATOR));
        List<Long> ids = new ArrayList<>();
        for (LogbookOperator row : rows) {
            if (row.getLogbookId() != null && !ids.contains(row.getLogbookId())) {
                ids.add(row.getLogbookId());
            }
        }
        return ids;
    }

    /**
     * 导入路径的簿自愈（ADIF / QLog / 整库 SQL 导入共用）。
     *
     * <p>两件事：① 老数据的日志簿可能没有 {@code callsign}（交付脚本的列清单漏了它），
     * 按台站补回来，否则列表里认不出这本属于哪个呼号；② 成员表为空时按
     * <b>呼号归属账号</b> 补 SUPER_ADMIN。</p>
     *
     * <p><b>OWNER 绝不回落到导入者</b>：呼号查不到归属账号时一条成员都不写，
     * 让它留在 {@code /api/admin/logbooks/orphans} 里由管理员绑定。</p>
     */
    @Transactional
    public Logbook healForImport(Logbook lb) {
        if (lb == null) {
            return null;
        }
        Logbook target = backfillCallsign(lb);
        healOwnership(target, ownerOfCallsign(target.getCallsign()));
        return target;
    }

    /**
     * 成员表为空时补一个 OWNER；已经有成员就完全不动 —— 自愈不能覆盖人工配置。
     *
     * @param ownerUserId 归属账号，{@code null} 或账号已不存在/已停用时不写任何成员行
     * @return 是否真的补了
     */
    private boolean healOwnership(Logbook lb, Long ownerUserId) {
        if (lb == null || lb.getId() == null) {
            return false;
        }
        long members = operatorMapper.selectCount(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, lb.getId()));
        if (members > 0) {
            return false;
        }
        Long owner = activeUserId(ownerUserId);
        if (owner == null) {
            return false;
        }
        LogbookOperator row = new LogbookOperator();
        row.setLogbookId(lb.getId());
        row.setUserId(owner);
        row.setRole(AccessService.SUPER_ADMIN);
        operatorMapper.insert(row);
        auditService.log("LOGBOOK_OWNER_HEAL", "logbook", lb.getId(), "成员表为空，按呼号归属补 SUPER_ADMIN user=" + owner);
        return true;
    }

    /**
     * 日志簿缺 {@code callsign} 时按台站补。
     *
     * <p>V19 之后同一呼号可以有多本（一个台站一本），补写不会再撞唯一索引。</p>
     */
    private Logbook backfillCallsign(Logbook lb) {
        if (lb == null || Texts.hasText(lb.getCallsign())) {
            return lb;
        }
        Station st = lb.getStationId() == null ? null : stationMapper.selectById(lb.getStationId());
        String callsign = baseCallsignOf(st);
        if (!Texts.hasText(callsign)) {
            return lb;
        }
        lb.setCallsign(callsign);
        logbookMapper.updateById(lb);
        auditService.log("LOGBOOK_CALLSIGN_BACKFILL", "logbook", lb.getId(), "按台站补归属呼号 " + callsign);
        return lb;
    }

    /** 呼号当前归属的账号；没有登记或没配归属返回 {@code null}。 */
    private Long ownerOfCallsign(String callsign) {
        if (!Texts.hasText(callsign)) {
            return null;
        }
        Callsign cs = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, Texts.upper(callsign)));
        return cs == null ? null : cs.getUserId();
    }

    /** 账号存在且状态为 ACTIVE 才认，否则视为「查不到」。 */
    private Long activeUserId(Long userId) {
        if (userId == null) {
            return null;
        }
        AppUser u = userMapper.selectById(userId);
        if (u == null || !"ACTIVE".equalsIgnoreCase(u.getStatus() == null ? "" : u.getStatus())) {
            return null;
        }
        return u.getId();
    }

    @Transactional
    public Logbook update(Long id, DomainDtos.LogbookRequest req, AuthUser user) {        Logbook lb = require(id);
        accessService.requireManage(id, user);
        lb.setName(req.name().trim());
        lb.setDescription(req.description());
        lb.setVisibility(req.visibility() == null ? lb.getVisibility() : req.visibility().toUpperCase(Locale.ROOT));
        logbookMapper.updateById(lb);
        auditService.log("LOGBOOK_UPDATE", "logbook", id, lb.getName());
        return lb;
    }

    @Transactional
    public void delete(Long id, AuthUser user, boolean force) {
        Logbook lb = require(id);
        accessService.requireManage(id, user);
        long qsoCount = qsoMapper.countByLogbook(id);
        if (qsoCount > 0 && !(user.isAdmin() && force)) {
            throw new BizException(400, "日志簿内还有 " + qsoCount + " 条 QSO，请先导出备份");
        }
        // 强制删除日志簿时必须连带清掉从属数据，否则 QSO 与卡片会指向一个不存在的日志簿。
        int cards = qslCardMapper.delete(Wrappers.<xyz.mlxkj.gbqlog.domain.entity.QslCard>lambdaQuery()
                .eq(xyz.mlxkj.gbqlog.domain.entity.QslCard::getLogbookId, id));
        if (qsoCount > 0) {
            qsoMapper.delete(Wrappers.<xyz.mlxkj.gbqlog.domain.entity.Qso>lambdaQuery()
                    .eq(xyz.mlxkj.gbqlog.domain.entity.Qso::getLogbookId, id));
        }
        logbookMapper.deleteById(id);
        auditService.log("LOGBOOK_DELETE", "logbook", id,
                lb.getName() + " qso=" + qsoCount + " cards=" + cards);
    }

    public List<Map<String, Object>> members(Long logbookId, AuthUser user) {
        accessService.requireManage(logbookId, user);
        List<LogbookOperator> rows = operatorMapper.selectList(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, AppUser> users = userMapper.selectBatchIds(
                        rows.stream().map(LogbookOperator::getUserId).toList())
                .stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (LogbookOperator row : rows) {
            AppUser u = users.get(row.getUserId());
            Map<String, Object> m = new HashMap<>();
            m.put("userId", row.getUserId());
            m.put("role", row.getRole());
            m.put("username", u == null ? null : u.getUsername());
            m.put("nickname", u == null ? null : u.getNickname());
            m.put("email", u == null ? null : u.getEmail());
            out.add(m);
        }
        return out;
    }

    @Transactional
    public void addMember(Long logbookId, DomainDtos.MemberRequest req, AuthUser user) {
        accessService.requireManage(logbookId, user);
        if (userMapper.selectById(req.userId()) == null) {
            throw BizException.notFound("用户");
        }
        String role = normalizeRole(req.role());
        if (AccessService.SUPER_ADMIN.equals(role) && !user.isAdmin()) {
            throw BizException.forbidden("只有全局管理员可以指定日志簿超级管理员");
        }
        LogbookOperator exists = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId)
                .eq(LogbookOperator::getUserId, req.userId()));
        if (exists != null) {
            exists.setRole(role);
            operatorMapper.updateById(exists);
        } else {
            LogbookOperator row = new LogbookOperator();
            row.setLogbookId(logbookId);
            row.setUserId(req.userId());
            row.setRole(role);
            operatorMapper.insert(row);
        }
        if (AccessService.OPERATOR.equals(role) || AccessService.SUPER_ADMIN.equals(role)) {
            promoteToOperator(req.userId());
        }
        auditService.log("MEMBER_ADD", "logbook", logbookId, "user=" + req.userId() + " role=" + role);
    }

    @Transactional
    public void removeMember(Long logbookId, Long userId, AuthUser user) {
        accessService.requireManage(logbookId, user);
        LogbookOperator row = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId)
                .eq(LogbookOperator::getUserId, userId));
        if (row == null) {
            return;
        }
        if (AccessService.SUPER_ADMIN.equals(row.getRole())) {
            throw new BizException(400, "不能移除日志簿超级管理员，请先由全局管理员转移归属");
        }
        operatorMapper.deleteById(row.getId());
        demoteIfNoOperatorRole(userId);
        auditService.log("MEMBER_REMOVE", "logbook", logbookId, "user=" + userId);
    }

    /**
     * 孤儿日志簿：成员表一个人都没有，但确实存着通联记录。
     *
     * <p>这是历史交付脚本直接插表留下的形态（{@code logbook_operator} 为空），
     * 结果是数据在库里、界面上谁都看不见。管理端据此逐个绑定归属账号。</p>
     */
    public List<Map<String, Object>> listOrphans() {
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery().orderByAsc(Logbook::getId));
        if (books.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> memberCounts = memberCounts(books.stream().map(Logbook::getId).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Logbook lb : books) {
            if (memberCounts.getOrDefault(lb.getId(), 0) > 0) {
                continue;
            }
            // 以实际行数为准：交付脚本没走应用层，logbook.qso_count 可能是 0 而实际有几百条
            long actual = qsoMapper.countByLogbook(lb.getId());
            if (actual <= 0) {
                continue;
            }
            Station st = lb.getStationId() == null ? null : stationMapper.selectById(lb.getStationId());
            Map<String, Object> m = new HashMap<>();
            m.put("id", lb.getId());
            m.put("callsign", lb.getCallsign());
            m.put("name", lb.getName());
            m.put("stationId", lb.getStationId());
            m.put("stationCallsign", st == null ? null : st.getCallsign());
            m.put("qsoCount", actual);
            m.put("declaredQsoCount", lb.getQsoCount());
            m.put("operatorCount", 0);
            m.put("visibility", lb.getVisibility());
            m.put("createdAt", lb.getCreatedAt());
            out.add(m);
        }
        return out;
    }

    /**
     * 把日志簿绑定给一个账号（写成 OWNER），绑定后该账号即可正常读写。
     *
     * <p>顺带按实际行数重算 {@code qso_count}：孤儿簿的计数本来就没被应用层维护过。</p>
     */
    @Transactional
    public Map<String, Object> bindOwner(Long logbookId, Long userId) {
        Logbook lb = require(logbookId);
        if (userId == null) {
            throw new BizException(400, "请选择要绑定的账号");
        }
        if (activeUserId(userId) == null) {
            throw new BizException(400, "账号不存在或已停用");
        }
        LogbookOperator row = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId)
                .eq(LogbookOperator::getUserId, userId));
        if (row == null) {
            row = new LogbookOperator();
            row.setLogbookId(logbookId);
            row.setUserId(userId);
            row.setRole(AccessService.SUPER_ADMIN);
            operatorMapper.insert(row);
        } else {
            row.setRole(AccessService.SUPER_ADMIN);
            operatorMapper.updateById(row);
        }
        int actual = resyncQsoCount(logbookId);
        promoteToOperator(userId);
        auditService.log("LOGBOOK_OWNER_BIND", "logbook", logbookId,
                (lb.getCallsign() == null ? "" : lb.getCallsign() + " ") + "归属账号 user=" + userId);

        Map<String, Object> out = new HashMap<>();
        out.put("logbookId", logbookId);
        out.put("userId", userId);
        out.put("role", AccessService.SUPER_ADMIN);
        out.put("qsoCount", actual);
        return out;
    }

    /** 按实际行数重算冗余计数（导入、绑定归属、整库 SQL 导入后都要用）。 */
    @Transactional
    public int resyncQsoCount(Long logbookId) {
        long actual = qsoMapper.countByLogbook(logbookId);
        Logbook patch = new Logbook();
        patch.setId(logbookId);
        patch.setQsoCount((int) actual);
        logbookMapper.updateById(patch);
        return (int) actual;
    }

    /**
     * 整库 SQL 导入后的自愈之一：给 {@code callsign} 为空的日志簿按台站补回来。
     *
     * <p>1.8.0 交付脚本的 {@code INSERT INTO logbook} 列清单里没有 {@code callsign}，
     * 导进来就是一堆「无主簿」；用户随后建台站时 {@code ensureForCallsign} 按呼号查不到，
     * 会再建一本同名空簿，数据就分裂了。</p>
     *
     * @return 补上的本数
     */
    @Transactional
    public int backfillCallsigns() {
        int filled = 0;
        for (Logbook lb : logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .isNull(Logbook::getCallsign))) {
            if (Texts.hasText(backfillCallsign(lb).getCallsign())) {
                filled++;
            }
        }
        return filled;
    }

    /**
     * 整库 SQL 导入后的自愈之二：成员表为空的日志簿，按呼号归属补一个 OWNER。
     *
     * <p>呼号没有归属账号的（交付数据里常见）一条都不写，留在孤儿列表等管理员绑定。</p>
     *
     * @return 补上所有者的本数
     */
    @Transactional
    public int healOrphanOwnership() {
        int healed = 0;
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery().orderByAsc(Logbook::getId));
        Map<Long, Integer> memberCounts = memberCounts(books.stream().map(Logbook::getId).toList());
        for (Logbook lb : books) {
            if (memberCounts.getOrDefault(lb.getId(), 0) > 0) {
                continue;
            }
            if (healOwnership(lb, ownerOfCallsign(lb.getCallsign()))) {
                healed++;
            }
        }
        return healed;
    }

    /**
     * 呼号归属转移时把成员关系一起搬过去。
     *
     * <p>新用户写成 OWNER；原用户若原本是 OWNER 则降为 OPERATOR（<b>不删成员行</b>，
     * 也绝不因此删除账号或令牌）；原用户本来只是 OPERATOR/VIEWER 的不动，
     * 否则「降级」反而变成升级。</p>
     *
     * @return 受影响的日志簿本数
     */
    @Transactional
    public int transferMembers(String callsign, Long newUserId, Long oldUserId) {
        if (!Texts.hasText(callsign) || newUserId == null) {
            return 0;
        }
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getCallsign, Texts.upper(callsign)));
        for (Logbook lb : books) {
            LogbookOperator target = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                    .eq(LogbookOperator::getLogbookId, lb.getId())
                    .eq(LogbookOperator::getUserId, newUserId));
            if (target == null) {
                target = new LogbookOperator();
                target.setLogbookId(lb.getId());
                target.setUserId(newUserId);
                target.setRole(AccessService.SUPER_ADMIN);
                operatorMapper.insert(target);
            } else {
                target.setRole(AccessService.SUPER_ADMIN);
                operatorMapper.updateById(target);
            }
            if (oldUserId == null || oldUserId.equals(newUserId)) {
                continue;
            }
            LogbookOperator old = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                    .eq(LogbookOperator::getLogbookId, lb.getId())
                    .eq(LogbookOperator::getUserId, oldUserId));
            if (old != null && AccessService.SUPER_ADMIN.equals(old.getRole())) {
                old.setRole(AccessService.OPERATOR);
                operatorMapper.updateById(old);
            }
        }
        return books.size();
    }

    public List<Map<String, Object>> searchUsers(String keyword) {        List<AppUser> users = userMapper.selectList(Wrappers.<AppUser>lambdaQuery()
                .and(w -> w.like(AppUser::getUsername, keyword).or().like(AppUser::getNickname, keyword))
                .last("LIMIT 20"));
        return users.stream().map(u -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", u.getId());
            m.put("username", u.getUsername());
            m.put("nickname", u.getNickname());
            return m;
        }).toList();
    }

    public Logbook require(Long id) {
        Logbook lb = logbookMapper.selectById(id);
        if (lb == null) {
            throw BizException.notFound("日志簿");
        }
        return lb;
    }

    public long qsoCount(Long logbookId) {
        return qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery().eq(Qso::getLogbookId, logbookId));
    }

    private String normalizeRole(String role) {
        String r = role == null ? "" : role.toUpperCase(Locale.ROOT);
        if ("OWNER".equals(r)) {
            r = AccessService.SUPER_ADMIN;
        }
        if (!List.of(AccessService.SUPER_ADMIN, AccessService.OPERATOR, AccessService.VIEWER).contains(r)) {
            throw new BizException(400, "角色仅支持 SUPER_ADMIN/OPERATOR/VIEWER");
        }
        return r;
    }

    /** 授予操作员/超级管理员成员关系时，账号类型自动升为 OPERATOR。 */
    private void promoteToOperator(Long userId) {
        AppUser u = userMapper.selectById(userId);
        if (u != null && !"SYSTEM_ADMIN".equals(u.getRole()) && !"OPERATOR".equals(u.getRole())) {
            u.setRole("OPERATOR");
            u.setUpdatedAt(Times.now());
            userMapper.updateById(u);
        }
    }

    /** 失去最后一条操作员/超级管理员成员关系时，账号降为访客。 */
    private void demoteIfNoOperatorRole(Long userId) {
        long left = operatorMapper.selectCount(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getUserId, userId)
                .in(LogbookOperator::getRole,
                        List.of(AccessService.SUPER_ADMIN, AccessService.OPERATOR)));
        if (left > 0) {
            return;
        }
        AppUser u = userMapper.selectById(userId);
        if (u != null && !"SYSTEM_ADMIN".equals(u.getRole())) {
            u.setRole("VISITOR");
            u.setUpdatedAt(Times.now());
            userMapper.updateById(u);
        }
    }
}
