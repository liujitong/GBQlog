package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Device;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Flags;
import xyz.mlxkj.gbqlog.util.DxccNames;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StatService {

    private final QsoMapper qsoMapper;
    private final QslCardMapper qslCardMapper;
    private final AppUserMapper userMapper;
    private final LogbookMapper logbookMapper;
    private final StationMapper stationMapper;
    private final CallsignMapper callsignMapper;
    private final DeviceMapper deviceMapper;
    private final QsoService qsoService;
    private final AccessService accessService;
    private final xyz.mlxkj.gbqlog.config.AppProperties props;
    private final DxccNames dxccNames;
    private final DxccService dxccService;

    /**
     * 单本日志簿统计。
     *
     * <p><b>细粒度权限</b>：能管理该日志簿（日志簿超级管理员 / 全局管理员）看全量；
     * 仅 OPERATOR / VIEWER 时只看本人创建的 QSO 与卡片，字段结构保持不变，
     * 前端无须区分两种口径。</p>
     */
    /**
     * 仪表板：系统运行 / QSL 卡片 / 设备/台站视角，而不是 QSO 明细统计。
     */
    public Map<String, Object> dashboard(Long logbookId, AuthUser user) {
        Map<String, Object> base;
        List<Logbook> books;
        if (logbookId != null) {
            accessService.requireRead(logbookId, user);
            base = logbookStats(logbookId, user);
            books = List.of(logbookMapper.selectById(logbookId));
        } else {
            books = readableLogbooks(user);
            base = allStats(user);
        }
        Long uid = user.id();
        long devices = user.isAdmin()
                ? deviceMapper.selectCount(null)
                : deviceMapper.selectCount(Wrappers.<Device>lambdaQuery().eq(Device::getOwnerUserId, uid));
        long stations;
        if (user.isAdmin()) {
            stations = stationMapper.selectCount(null);
        } else if (logbookId != null) {
            Logbook lb = logbookMapper.selectById(logbookId);
            stations = lb == null || lb.getCallsign() == null ? 0
                    : stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                            .eq(Station::getBaseCallsign, lb.getCallsign()));
        } else {
            stations = stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                    .eq(Station::getOwnerUserId, uid));
        }
        List<QslCard> cards = qslCardMapper.selectList(
                scopedCards(logbookId != null ? scopeOfLogbook(logbookId, user) : scopeOfAll(user, books))
                        .orderByDesc("id").last("LIMIT 8"));
        List<Map<String, Object>> recentCards = new ArrayList<>();
        for (QslCard c : cards) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.getId());
            row.put("qslNo", c.getQslNo());
            row.put("direction", c.getDirection());
            row.put("status", c.getStatus());
            row.put("contactCallsign", c.getContactCallsign());
            row.put("qslVia", c.getQslVia());
            row.put("createdAt", c.getCreatedAt());
            row.put("sentAt", c.getSentAt());
            row.put("signedAt", c.getSignedAt());
            recentCards.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("logbookCount", books.size());
        out.put("qsoTotal", base.getOrDefault("qsoTotal", 0));
        out.put("thisMonth", base.getOrDefault("thisMonth", 0));
        out.put("dxccCount", base.getOrDefault("dxccCount", 0));
        out.put("vucc", base.getOrDefault("vucc", 0));
        out.put("distance", base.getOrDefault("distance", Map.of()));
        out.put("grids4", base.getOrDefault("grids4", 0));
        out.put("grids6", base.getOrDefault("grids6", 0));
        out.put("qslPending", base.getOrDefault("qslPending", 0));
        out.put("qslSent", base.getOrDefault("qslSent", 0));
        out.put("qslRcvd", base.getOrDefault("qslRcvd", 0));
        out.put("cardOutNotSigned", base.getOrDefault("cardOutNotSigned", 0));
        out.put("cardOutSigned", base.getOrDefault("cardOutSigned", 0));
        long qsoTotal = ((Number) base.getOrDefault("qsoTotal", 0)).longValue();
        long receivedCards = ((Number) base.getOrDefault("qslRcvd", 0)).longValue();
        out.put("cardInReceived", receivedCards);
        out.put("cardInWaiting", Math.max(0, qsoTotal - receivedCards));
        out.put("devices", devices);
        out.put("stations", stations);
        out.put("recentCards", recentCards);
        out.put("recent", base.getOrDefault("recent", List.of()));
        out.put("byMonth", base.getOrDefault("byMonth", List.of()));
        out.put("byBand", base.getOrDefault("byBand", List.of()));
        out.put("byMode", base.getOrDefault("byMode", List.of()));
        out.put("byCountry", base.getOrDefault("byCountry", List.of()));
        out.put("version", props.getVersion());
        try {
            long up = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime();
            out.put("uptimeSeconds", up / 1000);
            out.put("startedAt", java.time.LocalDateTime.now().minusSeconds(up / 1000));
        } catch (Exception e) {
            out.put("uptimeSeconds", 0);
        }
        return out;
    }

    public Map<String, Object> logbookStats(Long logbookId, AuthUser user) {
        accessService.requireRead(logbookId, user);
        StatScope scope = scopeOfLogbook(logbookId, user);
        LocalDateTime now = Times.now();
        LocalDateTime thisMonth = now.withDayOfMonth(1).toLocalDate().atStartOfDay();
        LocalDateTime lastMonth = thisMonth.minusMonths(1);
        LocalDateTime thisYear = LocalDate.of(now.getYear(), 1, 1).atStartOfDay();
        LocalDateTime lastYear = LocalDate.of(now.getYear() - 1, 1, 1).atStartOfDay();
        LocalDateTime nextYear = LocalDate.of(now.getYear() + 1, 1, 1).atStartOfDay();

        Map<String, Object> m = new LinkedHashMap<>();
        long total = count(scope, null);
        m.put("qsoTotal", total);
        m.put("dxccCount", dxccCount(scope));
        m.put("activeDays", activeDays(scope));
        putConfirmAndGridStats(m, scope, total);
        m.put("thisMonth", count(scope, w -> w.ge("qso_time_utc", thisMonth).lt("qso_time_utc", thisMonth.plusMonths(1))));
        m.put("lastMonth", count(scope, w -> w.ge("qso_time_utc", lastMonth).lt("qso_time_utc", thisMonth)));
        m.put("thisYear", count(scope, w -> w.ge("qso_time_utc", thisYear).lt("qso_time_utc", nextYear)));
        m.put("lastYear", count(scope, w -> w.ge("qso_time_utc", lastYear).lt("qso_time_utc", thisYear)));
        m.put("byBand", pairs(group(scope, "COALESCE(band,'UNKNOWN')")));
        m.put("byMode", pairs(group(scope, "COALESCE(mode,'UNKNOWN')")));
        m.put("byCountry", countryPairs(group(scope, "COALESCE(country,'Unknown')")));
        m.put("byMonth", monthly(monthGroups(scope)));
        m.put("byOperator", operatorCounts(group(scope, "COALESCE(operator_user_id, 0)")));
        m.put("byStation", pairs(group(scope, "COALESCE(station_callsign,'UNKNOWN')")));
        m.put("qslPending", pendingCardCount(scope));
        putCardStats(m, scope);
        List<Qso> recent = qsoMapper.selectList(scoped(scope)
                .orderByDesc("qso_time_utc")
                .last("LIMIT 8"));
        m.put("recent", qsoService.toViews(recent));
        return m;
    }

    /**
     * 统计范围：把「能看全量的日志簿」和「只能看本人数据的日志簿」收敛成一个范围对象。
     *
     * <ul>
     *   <li>{@code admin=true}：系统管理员，全站数据，不加日志簿 / 操作员过滤；</li>
     *   <li>{@code logbookIds}：该用户能读到的日志簿；</li>
     *   <li>{@code fullIds}：其中能看全量的日志簿（日志簿超级管理员，或全局管理员）；</li>
     *   <li>{@code operatorUserId}：其余日志簿只统计这个用户本人的 QSO；null 表示不用再过滤。</li>
     * </ul>
     *
     * <p>同一个人可能在一本簿是 SUPER_ADMIN、在另一本是 OPERATOR，
     * 所以条件必须写成「{@code logbook_id IN (全量簿) OR operator_user_id = 本人}」，
     * 且统一限定在可读日志簿内：既不会漏掉自己的数据，也不会看到别的操作员的记录。</p>
     */
    private record StatScope(boolean admin, List<Long> logbookIds, List<Long> fullIds, Long operatorUserId) {

        /** 什么也看不到（未登录 / 无成员关系），用于防御性兜底。 */
        static StatScope anonymous() {
            return new StatScope(false, List.of(), List.of(), null);
        }

        /** 系统管理员：全站数据。 */
        static StatScope all() {
            return new StatScope(true, List.of(), List.of(), null);
        }

        /** 指定日志簿的全量数据。 */
        static StatScope full(List<Long> ids) {
            return new StatScope(false, List.copyOf(ids), List.copyOf(ids), null);
        }

        /** 指定日志簿里只统计本人的数据。 */
        static StatScope selfOnly(List<Long> ids, Long operatorUserId) {
            return new StatScope(false, List.copyOf(ids), List.of(), operatorUserId);
        }

        boolean noLogbooks() {
            return !admin && logbookIds.isEmpty();
        }
    }

    /** 单本日志簿的范围：能管理就看全量，否则只看本人。 */
    private StatScope scopeOfLogbook(Long logbookId, AuthUser user) {
        if (user != null && (accessService.canManage(logbookId, user)
                || AccessService.VIEWER.equals(accessService.role(logbookId, user)))) {
            return StatScope.full(List.of(logbookId));
        }
        return StatScope.selfOnly(List.of(logbookId), user == null ? null : user.id());
    }

    /**
     * 当前用户全部可读日志簿的合并范围：可管理的簿看全量，其余簿只看本人。
     *
     * <p>不能因为「在 A 簿是超管」就直接按全量统计 A∪B —— B 是操作员簿时
     * 会把别的操作员的 QSO 一起算进总数。每个簿分别定范围再合并（SQL 里用
     * {@code OR} 等价表达）才是正确口径。</p>
     */
    private StatScope scopeOfAll(AuthUser user, List<Logbook> books) {
        if (user == null) {
            return StatScope.anonymous();
        }
        if (user.isAdmin()) {
            return StatScope.all();
        }
        List<Long> readable = books.stream().map(Logbook::getId).toList();
        List<Long> managed = books.stream()
                .filter(b -> accessService.canManage(b.getId(), user)
                        || AccessService.VIEWER.equals(accessService.role(b.getId(), user)))
                .map(Logbook::getId)
                .toList();
        // 每本都能看全量（或没有日志簿）时，不需要再按操作员过滤
        if (managed.size() >= readable.size()) {
            return StatScope.full(readable);
        }
        return new StatScope(false, List.copyOf(readable), List.copyOf(managed), user.id());
    }

    /**
     * 按统计范围生成 QSO 查询条件：deleted=false + 可读日志簿 + （全量簿 OR 本人）。
     *
     * <p>注意 {@code fullIds} 与 {@code logbookIds} 都可能为空，空集合时用
     * {@code 1 = 0} 明确表达「查不到数据」，而不是把条件漏掉退化成全表。</p>
     */
    private QueryWrapper<Qso> scoped(StatScope scope) {
        QueryWrapper<Qso> w = new QueryWrapper<Qso>().eq("deleted", false);
        if (scope.admin()) {
            return w;
        }
        if (scope.logbookIds().isEmpty()) {
            w.apply("1 = 0");
            return w;
        }
        w.in("logbook_id", scope.logbookIds());
        if (scope.operatorUserId() != null) {
            if (scope.fullIds().isEmpty()) {
                w.eq("operator_user_id", scope.operatorUserId());
            } else {
                w.and(q -> q.in("logbook_id", scope.fullIds())
                        .or().eq("operator_user_id", scope.operatorUserId()));
            }
        }
        return w;
    }

    public Map<String, Object> globalStats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("users", userMapper.selectCount(null));
        m.put("logbooks", logbookMapper.selectCount(null));
        m.put("stations", stationMapper.selectCount(null));
        m.put("qsoTotal", qsoMapper.selectCount(null));
        m.put("qslCards", qslCardMapper.selectCount(null));
        m.put("activeUsers", userMapper.selectCount(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getStatus, "ACTIVE")));
        // 呼号已改为系统管理员预先配置，不再有「待审核申请」这一项
        m.put("callsigns", callsignMapper.selectCount(null));
        m.put("recentUsers", userMapper.selectList(Wrappers.<AppUser>lambdaQuery()
                        .orderByDesc(AppUser::getId).last("LIMIT 8"))
                .stream().map(u -> Map.of("id", u.getId(), "username", u.getUsername(),
                        "nickname", u.getNickname() == null ? "" : u.getNickname(),
                        "role", u.getRole(), "createdAt", u.getCreatedAt()))
                .toList());
        m.put("recentQso", qsoService.toViews(qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .orderByDesc(Qso::getQsoTimeUtc).last("LIMIT 8"))));
        return m;
    }

    /** 首页展示：用户所有可读日志簿的合计。 */
    public Map<String, Object> overview(AuthUser user) {
        List<Map<String, Object>> logbooks = readableLogbooks(user).stream()
                .map(l -> Map.<String, Object>of("id", l.getId(), "name", l.getName())).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("logbookCount", logbooks.size());
        m.put("logbooks", logbooks);
        m.put("stationCount", stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                .eq(!user.isAdmin(), Station::getOwnerUserId, user.id())));
        m.put("version", props.getVersion());
        return m;
    }

    /**
     * 全盘统计：把该用户能读到的**所有**日志簿合在一起统计，
     * 对应老版本管理员首页那种「跨日志簿」的口径。
     *
     * <p>与单本日志簿统计的区别只在于数据集范围，指标保持一致，
     * 另外补充 QSL/LoTW 的完成度，便于判断「通联质量」而不只是数量。</p>
     */
    /**
     * 补充确认 / LoTW / eQSL / 网格统计。单日志簿与全盘统计共用，
     * 避免两个接口字段口径不一致（此前单簿统计这些字段是 null，页面显示「—」）。
     */
    /** POTA 公园统计：去掉空值，按参考编号计数。 */
    private List<Map<String, Object>> potaPairs(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Map<String, Object> r : rows) {
            Object k = r.get("k");
            String ref = k == null ? "" : String.valueOf(k).trim();
            if (ref.isEmpty() || "UNKNOWN".equalsIgnoreCase(ref)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", ref);
            item.put("value", number(r.get("v")));
            out.add(item);
        }
        return out;
    }

    private void putConfirmAndGridStats(Map<String, Object> m, StatScope scope, long total) {
        // 一次聚合查询算完 8 个确认/卡片计数，避免整表被重复扫描 8 次（大数据量下差异明显）
        long qslSent = 0, qslRcvd = 0, confirmed = 0, signed = 0;
        long lotwSent = 0, lotwRcvd = 0, eqslSent = 0, eqslRcvd = 0;
        if (!scope.noLogbooks()) {
            List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope).select(
                    "SUM(CASE WHEN qsl_sent = 'Y' THEN 1 ELSE 0 END) AS qslsent",
                    "SUM(CASE WHEN qsl_rcvd = 'Y' THEN 1 ELSE 0 END) AS qslrcvd",
                    "SUM(CASE WHEN confirmed_at IS NOT NULL OR qsl_rcvd = 'Y' OR lotw_rcvd = 'Y' OR eqsl_rcvd = 'Y' THEN 1 ELSE 0 END) AS confirmed",
                    "SUM(CASE WHEN signed_at IS NOT NULL THEN 1 ELSE 0 END) AS signed",
                    "SUM(CASE WHEN lotw_sent = 'Y' THEN 1 ELSE 0 END) AS lotwsent",
                    "SUM(CASE WHEN lotw_rcvd = 'Y' THEN 1 ELSE 0 END) AS lotwrcvd",
                    "SUM(CASE WHEN eqsl_sent = 'Y' THEN 1 ELSE 0 END) AS eqslsent",
                    "SUM(CASE WHEN eqsl_rcvd = 'Y' THEN 1 ELSE 0 END) AS eqslrcvd"));
            if (!rows.isEmpty() && rows.get(0) != null) {
                Map<String, Object> r = rows.get(0);
                qslSent = number(r.get("qslsent")).longValue();
                qslRcvd = number(r.get("qslrcvd")).longValue();
                confirmed = number(r.get("confirmed")).longValue();
                signed = number(r.get("signed")).longValue();
                lotwSent = number(r.get("lotwsent")).longValue();
                lotwRcvd = number(r.get("lotwrcvd")).longValue();
                eqslSent = number(r.get("eqslsent")).longValue();
                eqslRcvd = number(r.get("eqslrcvd")).longValue();
            }
        }
        m.put("qslSent", qslSent);
        m.put("qslRcvd", qslRcvd);
        // 「对方已签收」只由寄出卡的 SIGNED 写入；来卡是本人签收，记在 qsl_rcvd，不进这个数
        m.put("signed", signed);
        m.put("lotwSent", lotwSent);
        m.put("lotwRcvd", lotwRcvd);
        m.put("eqslSent", eqslSent);
        m.put("eqslRcvd", eqslRcvd);
        m.put("confirmed", confirmed);
        m.put("confirmRate", total == 0 ? 0 : Math.round(confirmed * 1000.0 / total) / 10.0);

        // 已通联网格：4 位 / 6 位分别去重（4 位包含 6 位的前 4 位）
        int[] grids = gridCounts(scope);
        m.put("grids4", grids[0]);
        m.put("grids6", grids[1]);
        // VUCC 不是“所有波段的网格数”，而是 6m 及以上 VHF/UHF 波段的 4 位网格去重。
        List<Map<String, Object>> vuccRows = scope.noLogbooks() ? List.of()
                : qsoMapper.selectMaps(scoped(scope)
                .select("COUNT(DISTINCT LEFT(grid,4)) AS v")
                .isNotNull("grid").apply("CHAR_LENGTH(grid) >= 4")
                .in("band", List.of("6m", "2m", "70cm", "23cm", "13cm", "9cm", "6cm", "3cm", "1.25m", "33cm")));
        m.put("vucc", vuccRows.isEmpty() ? 0 : number(vuccRows.get(0).get("v")).longValue());
        putDistanceStats(m, scope);
    }

    /** 4 位 / 6 位网格去重数：只有 4 位网格时用坐标反算 6 位，与地图页 6 位方格口径一致。 */
    private int[] gridCounts(StatScope scope) {
        if (scope.noLogbooks()) {
            return new int[]{0, 0};
        }
        java.util.Set<String> g4 = new java.util.HashSet<>();
        java.util.Set<String> g6 = new java.util.HashSet<>();
        List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope).select("grid", "lat", "lon"));
        for (Map<String, Object> r : rows) {
            if (r == null) {
                continue;
            }
            String g = r.get("grid") == null ? "" : String.valueOf(r.get("grid")).trim().toUpperCase(Locale.ROOT);
            if (g.length() < 6 && r.get("lat") != null && r.get("lon") != null) {
                try {
                    String derived = xyz.mlxkj.gbqlog.util.GridUtil.fromLatLon(
                            new java.math.BigDecimal(String.valueOf(r.get("lat"))),
                            new java.math.BigDecimal(String.valueOf(r.get("lon"))));
                    if (derived != null && derived.length() >= 6) g = derived.toUpperCase(Locale.ROOT);
                } catch (Exception ignore) {
                    // 坐标异常就沿用原网格
                }
            }
            if (g.length() >= 4) g4.add(g.substring(0, 4));
            if (g.length() >= 6) g6.add(g.substring(0, 6));
        }
        return new int[]{g4.size(), g6.size()};
    }

    /** 活跃天数：至少有一条 QSO 的 UTC 日期数。 */
    private long activeDays(StatScope scope) {
        if (scope.noLogbooks()) {
            return 0;
        }
        List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope)
                .select("COUNT(DISTINCT CAST(qso_time_utc AS DATE)) AS v"));
        return rows.isEmpty() ? 0 : number(rows.get(0).get("v")).longValue();
    }

    /**
     * WAZ 覆盖的 CQ 分区数：优先用库里的 cqz，缺失时按呼号解析补全，
     * 与 QSO 列表展示的「推测分区」保持同一口径。
     */
    private long cqzCount(StatScope scope) {
        if (scope.noLogbooks()) {
            return 0;
        }
        List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope)
                .select("callsign", "cqz", "ituz"));
        Set<Integer> zones = new java.util.HashSet<>();
        for (Map<String, Object> r : rows) {
            Integer cqz = r.get("cqz") == null ? null : number(r.get("cqz")).intValue();
            Integer ituz = r.get("ituz") == null ? null : number(r.get("ituz")).intValue();
            String call = str(r.get("callsign"));
            if ((cqz == null || ituz == null) && call != null && !call.isBlank()) {
                DxccService.DxccInfo info = dxccService.resolve(call);
                if (cqz == null) cqz = info.cqZone();
                if (ituz == null) ituz = info.ituZone();
            }
            if (cqz != null && cqz >= 1 && cqz <= 40) {
                zones.add(cqz);
            }
        }
        return zones.size();
    }

    /** 按 my_grid / 对方 grid 计算大圆距离，给出总距离、赤道/地月倍数、最远/最近等。 */
    private void putDistanceStats(Map<String, Object> m, StatScope scope) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (scope.noLogbooks()) {
            out.put("qsoCount", 0);
            out.put("totalKm", 0);
            m.put("distance", out);
            return;
        }
        List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope)
                .select("id", "callsign", "my_grid", "my_lat", "my_lon", "grid", "lat", "lon"));
        int n = 0;
        double total = 0, max = -1, min = Double.MAX_VALUE;
        String maxCall = null, minCall = null;
        Long maxId = null, minId = null;
        for (Map<String, Object> r : rows) {
            Double d = xyz.mlxkj.gbqlog.util.GeoMath.distanceFromGrid(
                    str(r.get("my_grid")), dbl(r.get("my_lat")), dbl(r.get("my_lon")),
                    str(r.get("grid")), dbl(r.get("lat")), dbl(r.get("lon")));
            if (d == null) continue;
            n++;
            total += d;
            if (d > max) {
                max = d;
                maxCall = str(r.get("callsign"));
                maxId = r.get("id") instanceof Number x ? x.longValue() : null;
            }
            if (d < min) {
                min = d;
                minCall = str(r.get("callsign"));
                minId = r.get("id") instanceof Number x ? x.longValue() : null;
            }
        }
        out.put("qsoCount", n);
        out.put("totalKm", round(total, 0));
        out.put("equatorMultiple", round(total / xyz.mlxkj.gbqlog.util.GeoMath.EQUATOR_KM, 2));
        out.put("moonMultiple", round(total / xyz.mlxkj.gbqlog.util.GeoMath.MOON_KM, 3));
        out.put("lightSeconds", round(total / xyz.mlxkj.gbqlog.util.GeoMath.LIGHT_KM_PER_SECOND, 2));
        out.put("avgKm", n == 0 ? 0 : round(total / n, 0));
        out.put("maxKm", n == 0 ? 0 : round(max, 0));
        out.put("maxCallsign", maxCall);
        out.put("maxQsoId", maxId);
        out.put("minKm", n == 0 ? 0 : round(min, 0));
        out.put("minCallsign", minCall);
        out.put("minQsoId", minId);
        m.put("distance", out);
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static Double dbl(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        if (v == null) return null;
        try {
            return Double.valueOf(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double round(double v, int scale) {
        return java.math.BigDecimal.valueOf(v).setScale(scale, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * DXCC 实体数：按 country 去重（qso.dxcc 数字列没有可靠写入）。
     * Unknown / 空值不是实体，与全盘统计及公开统计保持同一口径。
     */
    private long dxccCount(StatScope scope) {
        if (scope.noLogbooks()) {
            return 0;
        }
        List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope)
                .select("COUNT(DISTINCT country) AS v")
                .isNotNull("country").ne("country", "Unknown").ne("country", ""));
        return rows.isEmpty() ? 0 : number(rows.get(0).get("v")).longValue();
    }

    /** 按年、月分组计数（趋势图数据源）。 */
    private List<Map<String, Object>> monthGroups(StatScope scope) {
        if (scope.noLogbooks()) {
            return List.of();
        }
        return qsoMapper.selectMaps(scoped(scope)
                .select("YEAR(qso_time_utc) AS y", "MONTH(qso_time_utc) AS m", "COUNT(*) AS v")
                .groupBy("YEAR(qso_time_utc)", "MONTH(qso_time_utc)")
                .orderByAsc("y").orderByAsc("m"));
    }

    public Map<String, Object> allStats(AuthUser user) {
        List<Logbook> books = readableLogbooks(user);
        List<Long> ids = books.stream().map(Logbook::getId).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("logbookCount", ids.size());
        if (ids.isEmpty()) {
            m.put("qsoTotal", 0);
            m.put("byBand", List.of());
            m.put("byMode", List.of());
            m.put("byCountry", List.of());
            m.put("byMonth", List.of());
            m.put("byStation", List.of());
            m.put("byOperator", List.of());
            m.put("byPota", List.of());
            m.put("qslSent", 0);
            m.put("qslRcvd", 0);
            m.put("dxccCount", 0);
            m.put("activeDays", 0);
            m.put("lotwSent", 0);
            m.put("lotwRcvd", 0);
            m.put("eqslSent", 0);
            m.put("eqslRcvd", 0);
            m.put("confirmed", 0);
            m.put("signed", 0);
            m.put("confirmRate", 0);
            m.put("grids4", 0);
            m.put("grids6", 0);
            m.put("cardOutNotSigned", 0);
            m.put("cardOutSigned", 0);
            m.put("cardInReceived", 0);
            m.put("cardInWaiting", 0);
            m.put("recent", List.of());
            return m;
        }

        // 范围逐个日志簿判定后再合并：自己是超管的簿看全量，其余簿只看本人，
        // 避免「在别处是超管」就把操作员簿里其他人的 QSO 也统计进来。
        StatScope scope = scopeOfAll(user, books);
        long total = count(scope, null);
        m.put("qsoTotal", total);
        putConfirmAndGridStats(m, scope, total);
        putCardStats(m, scope);
        m.put("activeDays", activeDays(scope));

        // DXCC 需要按实体去重，不能用 count(*)。
        // 注意：qso.dxcc 这个数字列并没有被写入（实体解析只落到 country/cont/cqz/ituz），
        // 所以这里必须按 country 去重，与单日志簿统计保持同一口径，
        // 否则全盘统计的「DXCC 实体」会永远是 0。
        m.put("dxccCount", dxccCount(scope));
        // 完成度：已确认 / 总数，前端直接画进度条（confirmRate 已由公共方法写入）

        m.put("byBand", pairs(group(scope, "COALESCE(band,'UNKNOWN')")));
        m.put("byMode", pairs(group(scope, "COALESCE(mode,'UNKNOWN')")));
        m.put("byCountry", countryPairs(group(scope, "COALESCE(country,'UNKNOWN')")));
        m.put("byPota", potaPairs(group(scope, "UPPER(COALESCE(pota_ref,''))")));
        m.put("byStation", pairs(group(scope, "COALESCE(station_callsign,'UNKNOWN')")));
        m.put("byOperator", operatorCounts(group(scope, "COALESCE(operator_user_id, 0)")));
        m.put("byMonth", monthly(monthGroups(scope)));

        m.put("recent", qsoService.toViews(qsoMapper.selectList(scoped(scope)
                .orderByDesc("qso_time_utc").last("LIMIT 8"))));
        return m;
    }

    /**
     * 地图点位：按「呼号」聚合后返回带坐标的点，供地图图层渲染。
     *
     * <p>聚合在数据库里完成（GROUP BY + AVG 坐标），既避免把几万条明细拉进内存，
     * 也保证同一呼号只落一个点。坐标本身就是 ADIF 里 GRIDSQUARE 反算出的
     * 网格中心，精度约 5～10 km，不构成对个人精确位置的披露。</p>
     *
     * <p>另外附带按国家/地区、按网格的汇总，地图不可用（未配置地图密钥）时
     * 前端仍能用列表与柱状图展示同样的地理分布。</p>
     */
    /**
     * 二维通联地图：按呼号聚合气泡，坐标取 ADIF GRIDSQUARE 的网格中心（约 5–10 km 精度），
     * 一条 QSO 没有 lat/lon 时用它的 grid 现算，保证「有网格就能上图」。
     *
     * <p>同时返回台站列表（本机呼号 / QTH / 网格 / 坐标），前端用它画台站标记，
     * 并按台站筛选气泡 —— 同一执照呼号在多地设台时，地图上能分清是哪一本日志簿的数据。</p>
     *
     * @param stationId 只看某个台站；为空看全部
     */
    public Map<String, Object> geoPoints(AuthUser user, int limit, Long stationId) {
        List<Logbook> books = readableLogbooks(user);
        List<Long> ids = books.stream().map(Logbook::getId).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> stations = readableStations(user);
        if (ids.isEmpty()) {
            m.put("countries", List.of());
            m.put("grids", List.of());
            m.put("points", List.of());
            m.put("stations", stations);
            m.put("mapped", 0);
            m.put("total", 0);
            return m;
        }
        int cap = Math.min(Math.max(limit, 100), 5000);
        // 细粒度权限：能管理的日志簿看全量，其余日志簿只看本人的 QSO
        StatScope scope = scopeOfAll(user, books);

        m.put("countries", countryPairs(group(scope, "COALESCE(country,'UNKNOWN')")));
        m.put("grids", pairs(group(scope, "COALESCE(grid,'UNKNOWN')")));
        m.put("total", count(scope, null));

        QueryWrapper<Qso> w = scoped(scope)
                .select("callsign", "country", "lat", "lon", "grid", "station_id");
        if (stationId != null) {
            w.eq("station_id", stationId);
        }
        w.last("LIMIT 50000");
        List<Map<String, Object>> rows = qsoMapper.selectMaps(w);

        Map<String, Map<String, Object>> byCall = new LinkedHashMap<>();
        Map<Long, Long> countByStation = new HashMap<>();
        int mapped = 0;
        for (Map<String, Object> r : rows) {
            Object sidObj = r.get("station_id");
            Long sid = sidObj == null ? null : ((Number) sidObj).longValue();
            if (sid != null) {
                countByStation.merge(sid, 1L, Long::sum);
            }
            double[] ll = null;
            if (r.get("lat") != null && r.get("lon") != null) {
                ll = new double[]{number(r.get("lat")).doubleValue(), number(r.get("lon")).doubleValue()};
            } else if (r.get("grid") != null) {
                ll = xyz.mlxkj.gbqlog.util.GridUtil.toLatLon(String.valueOf(r.get("grid")));
            }
            if (ll == null) {
                continue;
            }
            mapped++;
            String call = String.valueOf(r.get("callsign"));
            Map<String, Object> agg = byCall.computeIfAbsent(call, k -> {
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("callsign", k);
                a.put("sumLat", 0.0);
                a.put("sumLon", 0.0);
                a.put("count", 0L);
                return a;
            });
            agg.put("sumLat", (double) agg.get("sumLat") + ll[0]);
            agg.put("sumLon", (double) agg.get("sumLon") + ll[1]);
            agg.put("count", (long) agg.get("count") + 1);
            if (agg.get("country") == null && r.get("country") != null) {
                agg.put("country", String.valueOf(r.get("country")));
            }
            if (sid != null) {
                @SuppressWarnings("unchecked")
                Set<Long> set = (Set<Long>) agg.computeIfAbsent("stationIds", k -> new java.util.LinkedHashSet<Long>());
                set.add(sid);
            }
        }

        List<Map<String, Object>> points = new ArrayList<>();
        for (Map<String, Object> a : byCall.values()) {
            long n = (long) a.get("count");
            String country = a.get("country") == null ? "" : String.valueOf(a.get("country"));
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("callsign", a.get("callsign"));
            p.put("country", country);
            p.put("countryZh", dxccNames.zh(country));
            p.put("countryEn", dxccNames.en(country));
            p.put("flag", Flags.ofEntity(country));
            String iso = Flags.iso2Of(country);
            p.put("flagIso2", iso == null ? null : iso.toLowerCase(Locale.ROOT));
            p.put("lat", ((double) a.get("sumLat")) / n);
            p.put("lon", ((double) a.get("sumLon")) / n);
            p.put("count", n);
            p.put("stationIds", a.getOrDefault("stationIds", Set.of()));
            points.add(p);
        }
        points.sort((x, y) -> Long.compare((long) y.get("count"), (long) x.get("count")));
        if (points.size() > cap) {
            points = new ArrayList<>(points.subList(0, cap));
        }
        for (Map<String, Object> s : stations) {
            Long id = (Long) s.get("id");
            s.put("qsoCount", countByStation.getOrDefault(id, 0L));
        }
        m.put("points", points);
        m.put("stations", stations);
        m.put("mapped", mapped);
        return m;
    }

    /** 当前账号可见的台站（地图上的「本台」标记）。 */
    private List<Map<String, Object>> readableStations(AuthUser user) {
        List<Station> list = stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .eq(!user.isAdmin(), Station::getOwnerUserId, user.id())
                .orderByAsc(Station::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Station s : list) {
            double[] ll = null;
            if (s.getLatitude() != null && s.getLongitude() != null) {
                ll = new double[]{s.getLatitude().doubleValue(), s.getLongitude().doubleValue()};
            } else if (s.getGrid() != null) {
                ll = xyz.mlxkj.gbqlog.util.GridUtil.toLatLon(s.getGrid());
            }
            if (ll == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.getId());
            row.put("name", s.getName());
            row.put("callsign", s.getCallsign());
            row.put("qth", s.getQth());
            row.put("grid", s.getGrid());
            row.put("lat", ll[0]);
            row.put("lon", ll[1]);
            row.put("country", s.getCountry());
            row.put("countryZh", dxccNames.zh(s.getCountry()));
            row.put("flag", Flags.ofEntity(s.getCountry()));
            String iso = Flags.iso2Of(s.getCountry());
            row.put("flagIso2", iso == null ? null : iso.toLowerCase(Locale.ROOT));
            out.add(row);
        }
        return out;
    }

    /** 中国省级行政区（含港澳台）与黄岩岛：省份完成度统计的固定分母。 */
    private static final List<String> CHINA_REGIONS = List.of(
            "北京市", "天津市", "河北省", "山西省", "内蒙古自治区",
            "辽宁省", "吉林省", "黑龙江省", "上海市", "江苏省",
            "浙江省", "安徽省", "福建省", "江西省", "山东省",
            "河南省", "湖北省", "湖南省", "广东省", "广西壮族自治区",
            "海南省", "重庆市", "四川省", "贵州省", "云南省",
            "西藏自治区", "陕西省", "甘肃省", "青海省", "宁夏回族自治区",
            "新疆维吾尔自治区", "中国香港", "中国澳门", "中国台湾", "黄岩岛");

    /**
     * 网格地图：Maidenhead 4/6 位方格覆盖 + DXCC/中国省份完成度。
     *
     * <p>前端用 4/6 位方格画半透明色块（颜色深浅 = 通联次数），台站用红色钉子；
     * 这里只做聚合，坐标由前端按网格字符串算，避免后端重复算一遍边界。</p>
     */
    public Map<String, Object> gridMap(AuthUser user) {
        List<Logbook> books = readableLogbooks(user);
        List<Long> ids = books.stream().map(Logbook::getId).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stations", readableStations(user));
        out.put("total", 0);
        out.put("mapped", 0);

        Map<String, long[]> g4 = new HashMap<>();
        Map<String, long[]> g6 = new HashMap<>();
        Map<String, long[]> byCountry = new HashMap<>();
        Map<String, long[]> byRegion = new HashMap<>();
        int mapped = 0;
        if (!ids.isEmpty()) {
            // 细粒度权限：能管理的日志簿看全量，其余日志簿只看本人的 QSO
            StatScope scope = scopeOfAll(user, books);
            List<Map<String, Object>> rows = qsoMapper.selectMaps(scoped(scope)
                    .select("country", "subdivision", "grid", "lat", "lon",
                            "qsl_rcvd AS qslr", "lotw_rcvd AS lotwr", "eqsl_rcvd AS eqslr",
                            "confirm_source AS csrc"));
            out.put("total", rows.size());
            for (Map<String, Object> r : rows) {
                boolean confirmed = yes(r.get("qslr")) || yes(r.get("lotwr")) || yes(r.get("eqslr"))
                        || (r.get("csrc") != null && !String.valueOf(r.get("csrc")).isBlank());
                String country = r.get("country") == null ? "" : String.valueOf(r.get("country")).trim();
                String grid = r.get("grid") == null ? "" : String.valueOf(r.get("grid")).trim().toUpperCase(Locale.ROOT);
                // 只有 4 位网格（或没写网格）时，用坐标反算 6 位，6 位视图才不会突然空掉
                if (grid.length() < 6 && r.get("lat") != null && r.get("lon") != null) {
                    try {
                        String derived = xyz.mlxkj.gbqlog.util.GridUtil.fromLatLon(
                                new java.math.BigDecimal(String.valueOf(r.get("lat"))),
                                new java.math.BigDecimal(String.valueOf(r.get("lon"))));
                        if (derived != null && derived.length() >= 6) {
                            grid = derived.toUpperCase(Locale.ROOT);
                        }
                    } catch (Exception ignore) {
                        // 坐标异常就沿用原网格
                    }
                }
                if (!country.isEmpty()) {
                    bump(byCountry, country, confirmed);
                }
                String region = chinaRegion(country, r.get("subdivision") == null ? null
                        : String.valueOf(r.get("subdivision")));
                if (region != null) {
                    bump(byRegion, region, confirmed);
                }
                if (grid.length() >= 4) {
                    mapped++;
                    bump(g4, grid.substring(0, 4), confirmed);
                    if (grid.length() >= 6) {
                        bump(g6, grid.substring(0, 6), confirmed);
                    }
                }
            }
        }
        out.put("mapped", mapped);
        out.put("grids4", gridRows(g4));
        out.put("grids6", gridRows(g6));

        // DXCC：分母用内置实体表（346），分子是实际通联过的实体
        List<Map<String, Object>> dxcc = new ArrayList<>();
        for (Map.Entry<String, long[]> e : byCountry.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("country", e.getKey());
            row.put("nameZh", dxccNames.zh(e.getKey()));
            row.put("nameEn", dxccNames.en(e.getKey()));
            row.put("flag", xyz.mlxkj.gbqlog.util.Flags.ofEntity(e.getKey()));
            String iso = xyz.mlxkj.gbqlog.util.Flags.iso2Of(e.getKey());
            row.put("flagIso2", iso == null ? null : iso.toLowerCase(Locale.ROOT));
            row.put("count", e.getValue()[0]);
            row.put("confirmed", e.getValue()[1]);
            dxcc.add(row);
        }
        dxcc.sort((a, b) -> Long.compare((long) b.get("count"), (long) a.get("count")));
        Map<String, Object> dxccBox = new LinkedHashMap<>();
        dxccBox.put("worked", dxcc.size());
        dxccBox.put("total", dxccNames.size());
        dxccBox.put("rows", dxcc);
        out.put("dxcc", dxccBox);

        // 省份：分母固定 34 个省级行政区 + 黄岩岛，未通联也返回，前端才能画完成度
        List<Map<String, Object>> provinces = new ArrayList<>();
        int workedRegions = 0;
        for (String name : CHINA_REGIONS) {
            long[] v = byRegion.get(name);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", name);
            row.put("count", v == null ? 0 : v[0]);
            row.put("confirmed", v == null ? 0 : v[1]);
            if (v != null) {
                workedRegions++;
            }
            provinces.add(row);
        }
        Map<String, Object> provBox = new LinkedHashMap<>();
        provBox.put("worked", workedRegions);
        provBox.put("total", CHINA_REGIONS.size());
        provBox.put("rows", provinces);
        out.put("provinces", provBox);
        return out;
    }

    private static boolean yes(Object v) {
        return v != null && "Y".equalsIgnoreCase(String.valueOf(v));
    }

    private static void bump(Map<String, long[]> map, String key, boolean confirmed) {
        long[] v = map.computeIfAbsent(key, k -> new long[2]);
        v[0]++;
        if (confirmed) {
            v[1]++;
        }
    }

    private List<Map<String, Object>> gridRows(Map<String, long[]> map) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : map.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("grid", e.getKey());
            row.put("count", e.getValue()[0]);
            row.put("confirmed", e.getValue()[1]);
            rows.add(row);
        }
        rows.sort((a, b) -> Long.compare((long) b.get("count"), (long) a.get("count")));
        return rows;
    }

    /** 把一条 QSO 归到中国省级行政区/港澳台/黄岩岛；非中国或判不出时返回 null。 */
    private String chinaRegion(String country, String subdivision) {
        String zh = dxccNames.zh(country);
        if ("中国香港".equals(zh) || "中国澳门".equals(zh) || "中国台湾".equals(zh)) {
            return zh;
        }
        if ("黄岩岛".equals(zh) || "Scarborough Reef".equalsIgnoreCase(country)) {
            return "黄岩岛";
        }
        if (!"中国".equals(zh) && !"China".equalsIgnoreCase(country)) {
            return null;
        }
        if (subdivision == null) {
            return null;
        }
        String name = subdivision.trim();
        return CHINA_REGIONS.contains(name) ? name : null;
    }

    /**
     * 三维地球的数据源：**逐条 QSO**（不是按呼号聚合），每条带自己的坐标与状态。
     *
     * <p>与 {@link #geoPoints} 的区别：那个是给二维地图用的点聚合（同一呼号只落一个点），
     * 而地球要画「一条 QSO 一道弧线」，聚合后就看不出通了多少次、也分不出波段与时间。</p>
     *
     * <p>数据量靠 {@code limit} 兜底（默认 3000，上限 20000），按时间倒序取最近的，
     * 这样即使有十万条日志，地球上也只画最近的若干条，前端仍可显示「总计」。</p>
     *
     * <p>返回体刻意做窄：只给画图必需的字段。3000 条大约 400 KB，
     * nginx 开 gzip 后 60 KB 以内。</p>
     */
    /**
     * 解析地球点位坐标：本地经纬度优先，写反的自动交换；缺失时用 Maidenhead 网格推算。
     * 返回 null 表示无法定位（无坐标且无网格）。
     */
    private double[] resolveLatLon(Object latObj, Object lonObj, Object gridObj) {
        Double lat = null;
        Double lon = null;
        try {
            if (latObj != null && lonObj != null) {
                lat = number(latObj).doubleValue();
                lon = number(lonObj).doubleValue();
            }
        } catch (Exception ignore) {
            lat = null;
            lon = null;
        }
        if (lat != null && lon != null) {
            if (Math.abs(lat) > 90 && Math.abs(lon) <= 90) {
                double t = lat;
                lat = lon;
                lon = t;
            }
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
                return new double[]{lat, lon};
            }
        }
        if (gridObj != null) {
            String g = String.valueOf(gridObj).trim().toUpperCase(java.util.Locale.ROOT);
            if (!g.isEmpty()) {
                double[] ll = xyz.mlxkj.gbqlog.util.GridUtil.toLatLon(g);
                if (ll != null) {
                    return ll;
                }
            }
        }
        return null;
    }

    public Map<String, Object> globe(AuthUser user, int limit, Long stationId) {
        List<Logbook> logbooks = readableLogbooks(user);
        List<Long> ids = logbooks.stream().map(Logbook::getId).toList();
        int cap = Math.min(Math.max(limit, 100), 20000);

        Map<String, Object> m = new LinkedHashMap<>();
        // 台站是弧线的起点，坐标必须给全，否则前端只能把弧线画在地心
        List<Station> stations = stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .eq(!user.isAdmin(), Station::getOwnerUserId, user.id())
                .orderByAsc(Station::getId));
        List<Map<String, Object>> stationList = new ArrayList<>();
        for (Station s : stations) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.getId());
            row.put("callsign", s.getCallsign());
            row.put("name", s.getName());
            row.put("grid", s.getGrid());
            // 导入数据的台站常常只有网格没有经纬度；弧线需要起点坐标，这里用网格中心兜底
            Double lat = s.getLatitude() == null ? null : s.getLatitude().doubleValue();
            Double lon = s.getLongitude() == null ? null : s.getLongitude().doubleValue();
            if ((lat == null || lon == null) && s.getGrid() != null) {
                double[] ll = xyz.mlxkj.gbqlog.util.GridUtil.toLatLon(s.getGrid());
                if (ll != null) {
                    lat = ll[0];
                    lon = ll[1];
                }
            }
            row.put("lat", lat);
            row.put("lon", lon);
            row.put("qth", s.getQth());
            row.put("countryZh", dxccNames.zh(s.getCountry()));
            stationList.add(row);
        }
        m.put("stations", stationList);

        if (ids.isEmpty()) {
            m.put("points", List.of());
            m.put("total", 0);
            m.put("mapped", 0);
            m.put("uniqueCalls", 0);
            m.put("bands", List.of());
            m.put("modes", List.of());
            return m;
        }

        // 细粒度权限：能管理的日志簿看全量，其余日志簿只看本人的 QSO
        StatScope scope = scopeOfAll(user, logbooks);
        QueryWrapper<Qso> w = scoped(scope)
                // 列名一律起单字别名：项目开了 map-underscore-to-camel-case，
                // selectMaps 的 key 会被驼峰化，用别名读起来才不会踩 qso_time_utc / qsoTimeUtc 的坑
                .select("id", "callsign", "country", "band", "mode", "lat", "lon",
                        "qso_time_utc AS utc", "qsl_rcvd AS qslr", "lotw_rcvd AS lotwr",
                        "eqsl_rcvd AS eqslr", "station_id AS sid", "grid",
                        "confirm_source AS csrc");
        if (stationId != null) {
            w.eq("station_id", stationId);
        }
        QueryWrapper<Qso> countWrapper = scoped(scope);
        if (stationId != null) {
            countWrapper.eq("station_id", stationId);
        }
        long total = qsoMapper.selectCount(countWrapper);
        List<Map<String, Object>> rows = qsoMapper.selectMaps(w
                .orderByDesc("qso_time_utc").last("LIMIT " + cap));

        List<Map<String, Object>> points = new ArrayList<>();
        java.util.Set<String> calls = new java.util.HashSet<>();
        for (Map<String, Object> r : rows) {
            // 坐标来源：本地经纬度优先；缺失/写反时用网格推算。
            // 只有「无坐标且无网格」的记录才不显示；有 LoTW 确认但没有网格时无法定位，也跳过。
            double[] ll = resolveLatLon(r.get("lat"), r.get("lon"), r.get("grid"));
            if (ll == null) {
                continue;
            }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", number(r.get("id")).longValue());
            p.put("call", String.valueOf(r.get("callsign")));
            p.put("country", r.get("country") == null ? "" : String.valueOf(r.get("country")));
            p.put("countryZh", dxccNames.zh(r.get("country") == null ? null : String.valueOf(r.get("country"))));
            p.put("countryEn", dxccNames.en(r.get("country") == null ? null : String.valueOf(r.get("country"))));
            p.put("flag", Flags.ofEntity(r.get("country") == null ? null : String.valueOf(r.get("country"))));
            p.put("lat", ll[0]);
            p.put("lon", ll[1]);
            p.put("grid", r.get("grid") == null ? null : String.valueOf(r.get("grid")).trim().toUpperCase(java.util.Locale.ROOT));
            p.put("band", r.get("band") == null ? "" : String.valueOf(r.get("band")));
            p.put("mode", r.get("mode") == null ? "" : String.valueOf(r.get("mode")));
            p.put("utc", r.get("utc") == null ? null : String.valueOf(r.get("utc")));
            p.put("stationId", r.get("sid") == null ? null : number(r.get("sid")).longValue());
            // 任一渠道互认即算已确认，与页面「已确认」口径一致
            p.put("confirmed", yes(r.get("qslr")) || yes(r.get("lotwr")) || yes(r.get("eqslr")));
            points.add(p);
            calls.add(String.valueOf(r.get("callsign")));
        }

        m.put("points", points);
        m.put("total", total);
        m.put("mapped", points.size());
        m.put("uniqueCalls", calls.size());
        m.put("bands", pairs(group(scope, "COALESCE(band,'UNKNOWN')")));
        m.put("modes", pairs(group(scope, "COALESCE(mode,'UNKNOWN')")));
        return m;
    }

    /** 在「当前统计范围」内按条件计数；extra 为 null 表示不加额外条件。 */
    private long count(StatScope scope, java.util.function.Consumer<QueryWrapper<Qso>> extra) {
        if (scope.noLogbooks()) {
            return 0;
        }
        QueryWrapper<Qso> w = scoped(scope);
        if (extra != null) {
            extra.accept(w);
        }
        return qsoMapper.selectCount(w);
    }

    /** 卡片查询范围：与 QSO 一致，操作员只能看到自己创建的卡片。 */
    private QueryWrapper<QslCard> scopedCards(StatScope scope) {
        QueryWrapper<QslCard> w = new QueryWrapper<QslCard>();
        if (scope.admin()) {
            return w;
        }
        if (scope.logbookIds().isEmpty()) {
            w.apply("1 = 0");
            return w;
        }
        w.in("logbook_id", scope.logbookIds());
        if (scope.operatorUserId() != null) {
            if (scope.fullIds().isEmpty()) {
                w.eq("operator_user_id", scope.operatorUserId());
            } else {
                w.and(q -> q.in("logbook_id", scope.fullIds())
                        .or().eq("operator_user_id", scope.operatorUserId()));
            }
        }
        return w;
    }

    /**
     * 卡片状态统计。
     *
     * <p>口径按收发方向分开，因为两者的"签收"不是一回事：</p>
     * <ul>
     *   <li>{@code cardInReceived} 来卡已收（本人签收即完成，没有更细的状态）；</li>
     *   <li>{@code cardInWaiting} 来卡还在等（EXPECTED / REQUESTED）；</li>
     *   <li>{@code cardOutNotSigned} 寄出卡已寄出但<b>对方还没签收</b> —— 这就是"谁没签收"；</li>
     *   <li>{@code cardOutSigned} 寄出卡对方已签收。</li>
     * </ul>
     */
    private void putCardStats(Map<String, Object> m, StatScope scope) {
        m.put("cardOutNotSigned", cardCount(scope, "OUT", "SENT"));
        m.put("cardOutSigned", cardCount(scope, "OUT", "SIGNED"));
        m.put("cardInReceived", cardCount(scope, "IN", "RECEIVED"));
        m.put("cardInWaiting", cardCount(scope, "IN", "EXPECTED", "REQUESTED"));
    }

    private long cardCount(StatScope scope, String direction, String... statuses) {
        if (scope.noLogbooks()) {
            return 0;
        }
        return qslCardMapper.selectCount(scopedCards(scope)
                .eq("direction", direction)
                .in("status", (Object[]) statuses));
    }

    /** 待处理卡片数（不分方向），单本日志簿统计页「QSL 待处理」用。 */
    private long pendingCardCount(StatScope scope) {
        if (scope.noLogbooks()) {
            return 0;
        }
        return qslCardMapper.selectCount(scopedCards(scope).eq("status", "PENDING"));
    }

    private List<Map<String, Object>> group(StatScope scope, String expr) {
        if (scope.noLogbooks()) {
            return List.of();
        }
        return qsoMapper.selectMaps(scoped(scope)
                .select(expr + " AS k", "COUNT(*) AS v")
                .groupBy(expr).orderByDesc("v"));
    }

    private List<Logbook> readableLogbooks(AuthUser user) {
        return user.isAdmin()
                ? logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery())
                : logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .inSql(Logbook::getId, "SELECT logbook_id FROM logbook_operator WHERE user_id = " + user.id()
                        + (user.isVisitor() ? " AND role = 'VIEWER'" : "")));
    }

    private List<Map<String, Object>> pairs(List<Map<String, Object>> raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", String.valueOf(row.get("k")));
            item.put("value", number(row.get("v")));
            out.add(item);
        }
        return out;
    }

    /**
     * 按国家统计，附带国旗。
     *
     * <p>国旗由后端的 {@link Flags} 统一换算（emoji，离线可用），前端只负责渲染，
     * 避免把上百个 DXCC 实体→国家码的映射在前后端各维护一份。</p>
     */
    private List<Map<String, Object>> countryPairs(List<Map<String, Object>> raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            String name = String.valueOf(row.get("k"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", name);
            item.put("nameZh", dxccNames.zh(name));
            item.put("nameEn", dxccNames.en(name));
            item.put("value", number(row.get("v")));
            item.put("flag", Flags.ofEntity(name));
            String iso = Flags.iso2Of(name);
            item.put("flagIso2", iso == null ? null : iso.toLowerCase(Locale.ROOT));
            out.add(item);
        }
        return out;
    }

    private List<Map<String, Object>> monthly(List<Map<String, Object>> raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            Map<String, Object> item = new LinkedHashMap<>();
            int y = number(row.get("y")).intValue();
            int m = number(row.get("m")).intValue();
            item.put("month", String.format("%04d-%02d", y, m));
            item.put("value", number(row.get("v")));
            out.add(item);
        }
        return out;
    }

    private List<Map<String, Object>> operatorCounts(List<Map<String, Object>> raw) {
        List<Long> ids = raw.stream().map(r -> number(r.get("k")).longValue()).toList();
        Map<Long, AppUser> users = ids.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(ids).stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            Long id = number(row.get("k")).longValue();
            AppUser u = users.get(id);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", u == null ? ("用户#" + id) : u.getNickname());
            item.put("value", number(row.get("v")));
            out.add(item);
        }
        return out;
    }

    private Number number(Object v) {
        return v instanceof Number n ? n : 0;
    }

    private static LocalDate asLocalDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof LocalDateTime dt) return dt.toLocalDate();
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime().toLocalDate();
        String s = String.valueOf(v).trim();
        if (s.length() >= 10) {
            try {
                return LocalDate.parse(s.substring(0, 10));
            } catch (Exception ignore) {
                return null;
            }
        }
        return null;
    }

    private static LocalDateTime asLocalDateTime(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDateTime dt) return dt;
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime();
        if (v instanceof java.sql.Date d) return d.toLocalDate().atStartOfDay();
        if (v instanceof LocalDate d) return d.atStartOfDay();
        String s = String.valueOf(v).trim().replace(' ', 'T');
        try {
            return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s);
        } catch (Exception ignore) {
            try {
                return LocalDate.parse(s.substring(0, Math.min(10, s.length()))).atStartOfDay();
            } catch (Exception e) {
                return null;
            }
        }
    }

    private static Map<String, Object> award(String id, String name, String desc, long value,
                                              long target, String unit, String extra) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("id", id);
        a.put("name", name);
        a.put("desc", desc);
        a.put("value", value);
        a.put("target", target);
        a.put("unit", unit);
        a.put("extra", extra);
        a.put("percent", target <= 0 ? 0 : Math.min(100, Math.round(value * 1000.0 / target) / 10.0));
        return a;
    }

    private static void achievement(List<Map<String, Object>> list, String id, String title, String desc,
                                    String icon, long current, long target) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("id", id);
        a.put("title", title);
        a.put("desc", desc);
        a.put("icon", icon);
        a.put("current", current);
        a.put("target", target);
        a.put("achieved", current >= target);
        a.put("percent", target <= 0 ? 100 : Math.min(100, Math.round(current * 1000.0 / target) / 10.0));
        list.add(a);
    }

    /**
     * 通联实验室（实验性功能）：参考 Wavelog / QLog 等主流日志软件补充的活动日历、
     * 成就徽章、DXCC 时间线、奖项进度与波段×UTC 时段热力图。
     *
     * <p>全部基于当前用户可读日志簿的实时聚合，不新增数据表；口径与「全盘统计」一致，
     * 权限范围同样走 {@link #scopeOfAll(AuthUser, List)}。</p>
     */
    public Map<String, Object> labStats(AuthUser user) {
        List<Logbook> books = readableLogbooks(user);
        StatScope scope = scopeOfAll(user, books);
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", LocalDateTime.now(java.time.ZoneOffset.UTC));

        // 1) 一次聚合拿总量、活跃天数、波段/模式/大洲数与 LoTW/QSL 确认数
        long total = 0, activeDays = 0, bandCount = 0, modeCount = 0, continentCount = 0;
        long lotwRcvd = 0, qslRcvd = 0;
        List<Map<String, Object>> summary = qsoMapper.selectMaps(scoped(scope).select(
                "COUNT(*) AS total",
                "COUNT(DISTINCT CAST(qso_time_utc AS DATE)) AS days",
                "COUNT(DISTINCT band) AS bands",
                "COUNT(DISTINCT mode) AS modes",
                "COUNT(DISTINCT cont) AS conts",
                "SUM(CASE WHEN lotw_rcvd = 'Y' THEN 1 ELSE 0 END) AS lotwrcvd",
                "SUM(CASE WHEN qsl_rcvd = 'Y' THEN 1 ELSE 0 END) AS qslrcvd"));
        if (!summary.isEmpty() && summary.get(0) != null) {
            Map<String, Object> r = summary.get(0);
            total = number(r.get("total")).longValue();
            activeDays = number(r.get("days")).longValue();
            bandCount = number(r.get("bands")).longValue();
            modeCount = number(r.get("modes")).longValue();
            continentCount = number(r.get("conts")).longValue();
            lotwRcvd = number(r.get("lotwrcvd")).longValue();
            qslRcvd = number(r.get("qslrcvd")).longValue();
        }
        out.put("total", total);
        out.put("activeDays", activeDays);
        out.put("bandCount", bandCount);
        out.put("modeCount", modeCount);
        out.put("continentCount", continentCount);
        out.put("lotwRcvd", lotwRcvd);
        out.put("qslRcvd", qslRcvd);

        // 2) 每日通联量 → 活动热力图 + 连续通联天数（按 UTC 日期，与库内存储口径一致）
        Map<LocalDate, Long> dayCounts = new java.util.TreeMap<>();
        List<Map<String, Object>> dayRows = qsoMapper.selectMaps(scoped(scope)
                .select("CAST(qso_time_utc AS DATE) AS d", "COUNT(*) AS v")
                .groupBy("CAST(qso_time_utc AS DATE)"));
        for (Map<String, Object> r : dayRows) {
            LocalDate d = asLocalDate(r.get("d"));
            if (d != null) dayCounts.merge(d, number(r.get("v")).longValue(), Long::sum);
        }
        List<Map<String, Object>> heatDays = new ArrayList<>(365);
        LocalDate start = today.minusDays(364);
        for (int i = 0; i < 365; i++) {
            LocalDate d = start.plusDays(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("count", dayCounts.getOrDefault(d, 0L));
            heatDays.add(item);
        }
        long longestStreak = 0, run = 0;
        LocalDate prev = null;
        for (LocalDate d : dayCounts.keySet()) {
            if (dayCounts.getOrDefault(d, 0L) <= 0) continue;
            if (prev != null && d.equals(prev.plusDays(1))) run++;
            else run = 1;
            longestStreak = Math.max(longestStreak, run);
            prev = d;
        }
        long currentStreak = 0;
        LocalDate cursor = dayCounts.getOrDefault(today, 0L) > 0 ? today
                : (dayCounts.getOrDefault(today.minusDays(1), 0L) > 0 ? today.minusDays(1) : null);
        while (cursor != null && dayCounts.getOrDefault(cursor, 0L) > 0) {
            currentStreak++;
            cursor = cursor.minusDays(1);
        }
        Map<String, Object> bestDay = new LinkedHashMap<>();
        bestDay.put("date", null);
        bestDay.put("count", 0L);
        long bestCount = 0;
        for (Map.Entry<LocalDate, Long> e : dayCounts.entrySet()) {
            if (e.getValue() > bestCount) {
                bestCount = e.getValue();
                bestDay.put("date", e.getKey().toString());
                bestDay.put("count", e.getValue());
            }
        }
        Map<String, Object> activity = new LinkedHashMap<>();
        activity.put("days", heatDays);
        activity.put("activeDays", activeDays);
        activity.put("currentStreak", currentStreak);
        activity.put("longestStreak", longestStreak);
        activity.put("bestDay", bestDay);
        activity.put("year", today.getYear());
        out.put("activity", activity);

        // 3) 波段 × UTC 小时热力图
        Map<String, Long> bandTotals = new LinkedHashMap<>();
        Map<Integer, Long> hourTotals = new LinkedHashMap<>();
        java.util.Set<Integer> coveredHours = new java.util.HashSet<>();
        List<Map<String, Object>> hbRows = qsoMapper.selectMaps(scoped(scope)
                .select("HOUR(qso_time_utc) AS h", "COALESCE(band,'UNKNOWN') AS b", "COUNT(*) AS v")
                .groupBy("HOUR(qso_time_utc)", "COALESCE(band,'UNKNOWN')"));
        for (Map<String, Object> r : hbRows) {
            int h = number(r.get("h")).intValue();
            String b = r.get("b") == null ? "UNKNOWN" : String.valueOf(r.get("b"));
            long v = number(r.get("v")).longValue();
            bandTotals.merge(b, v, Long::sum);
            hourTotals.merge(h, v, Long::sum);
            coveredHours.add(h);
        }
        List<String> topBands = bandTotals.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .limit(8).map(Map.Entry::getKey).toList();
        List<Map<String, Object>> cells = new ArrayList<>();
        Map<String, Long> cellLookup = new HashMap<>();
        for (Map<String, Object> r : hbRows) {
            int h = number(r.get("h")).intValue();
            String b = r.get("b") == null ? "UNKNOWN" : String.valueOf(r.get("b"));
            if (topBands.contains(b)) cellLookup.put(b + "|" + h, number(r.get("v")).longValue());
        }
        long maxCell = 0;
        List<Long> hourList = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) hourList.add(hourTotals.getOrDefault(h, 0L));
        for (String b : topBands) {
            for (int h = 0; h < 24; h++) {
                long v = cellLookup.getOrDefault(b + "|" + h, 0L);
                maxCell = Math.max(maxCell, v);
                Map<String, Object> cell = new LinkedHashMap<>();
                cell.put("band", b);
                cell.put("hour", h);
                cell.put("count", v);
                cells.add(cell);
            }
        }
        int peakHour = 0;
        long peakCount = -1;
        for (int h = 0; h < 24; h++) {
            long v = hourTotals.getOrDefault(h, 0L);
            if (v > peakCount) {
                peakCount = v;
                peakHour = h;
            }
        }
        Map<String, Object> hourBand = new LinkedHashMap<>();
        hourBand.put("bands", topBands);
        hourBand.put("bandTotals", topBands.stream().map(b -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("band", b);
            item.put("count", bandTotals.getOrDefault(b, 0L));
            return item;
        }).toList());
        hourBand.put("cells", cells);
        hourBand.put("hourTotals", hourList);
        hourBand.put("maxCell", maxCell);
        hourBand.put("peakHour", peakHour);
        hourBand.put("peakCount", Math.max(0, peakCount));
        hourBand.put("hoursCovered", coveredHours.size());
        out.put("hourBand", hourBand);

        // 4) DXCC 时间线：每个实体首次通联的时间
        List<Map<String, Object>> dxRows = qsoMapper.selectMaps(scoped(scope)
                .select("country AS c", "MIN(qso_time_utc) AS t", "COUNT(*) AS v")
                .isNotNull("country").ne("country", "").ne("country", "Unknown")
                .groupBy("country"));
        List<Map<String, Object>> timeline = new ArrayList<>();
        Map<Integer, Long> newByYear = new java.util.TreeMap<>();
        for (Map<String, Object> r : dxRows) {
            String country = r.get("c") == null ? "" : String.valueOf(r.get("c"));
            if (country.isBlank()) continue;
            LocalDateTime first = asLocalDateTime(r.get("t"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("country", country);
            item.put("nameZh", dxccNames.zh(country));
            item.put("nameEn", dxccNames.en(country));
            item.put("flag", Flags.ofEntity(country));
            String iso2 = Flags.iso2Of(country);
            item.put("iso2", iso2 == null ? null : iso2.toLowerCase(Locale.ROOT));
            item.put("firstTime", first);
            item.put("firstDate", first == null ? null : first.toLocalDate().toString());
            item.put("count", number(r.get("v")).longValue());
            timeline.add(item);
            if (first != null) newByYear.merge(first.getYear(), 1L, Long::sum);
        }
        timeline.sort((a, b) -> {
            LocalDateTime at = (LocalDateTime) a.get("firstTime");
            LocalDateTime bt = (LocalDateTime) b.get("firstTime");
            if (at == null && bt == null) return 0;
            if (at == null) return 1;
            if (bt == null) return -1;
            return at.compareTo(bt);
        });
        List<Map<String, Object>> timelineYear = new ArrayList<>();
        newByYear.forEach((y, c) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("year", y);
            item.put("count", c);
            timelineYear.add(item);
        });
        Map<String, Object> dxccTimeline = new LinkedHashMap<>();
        dxccTimeline.put("total", timeline.size());
        dxccTimeline.put("items", timeline);
        dxccTimeline.put("byYear", timelineYear);
        out.put("dxccTimeline", dxccTimeline);

        // 5) 奖项进度：DXCC / WAS / WAZ / IOTA / VUCC / 网格 / POTA / WWFF / SOTA
        long dxccWorked = dxccCount(scope);
        List<Map<String, Object>> dxccConfirmedRows = qsoMapper.selectMaps(scoped(scope)
                .select("COUNT(DISTINCT country) AS v")
                .isNotNull("country").ne("country", "Unknown").ne("country", "")
                .and(w -> w.isNotNull("confirmed_at").or().eq("qsl_rcvd", "Y")
                        .or().eq("lotw_rcvd", "Y").or().eq("eqsl_rcvd", "Y")));
        long dxccConfirmed = dxccConfirmedRows.isEmpty() ? 0
                : number(dxccConfirmedRows.get(0).get("v")).longValue();
        int[] grids = gridCounts(scope);
        long vucc = 0;
        List<Map<String, Object>> vuccRows = qsoMapper.selectMaps(scoped(scope)
                .select("COUNT(DISTINCT LEFT(grid,4)) AS v")
                .isNotNull("grid").apply("CHAR_LENGTH(grid) >= 4")
                .in("band", List.of("6m", "2m", "70cm", "23cm", "13cm", "9cm", "6cm", "3cm", "1.25m", "33cm")));
        if (!vuccRows.isEmpty()) vucc = number(vuccRows.get(0).get("v")).longValue();
        List<Map<String, Object>> refRows = qsoMapper.selectMaps(scoped(scope).select(
                "COUNT(DISTINCT CASE WHEN country IN ('United States','United States of America','USA') AND CHAR_LENGTH(state) = 2 THEN UPPER(state) END) AS was",
                "COUNT(DISTINCT NULLIF(iota, '')) AS iota",
                "COUNT(DISTINCT NULLIF(pota_ref, '')) AS pota",
                "COUNT(DISTINCT NULLIF(wwff_ref, '')) AS wwff",
                "COUNT(DISTINCT NULLIF(sota_ref, '')) AS sota"));
        long was = 0, iota = 0, pota = 0, wwff = 0, sota = 0;
        if (!refRows.isEmpty() && refRows.get(0) != null) {
            Map<String, Object> r = refRows.get(0);
            was = number(r.get("was")).longValue();
            iota = number(r.get("iota")).longValue();
            pota = number(r.get("pota")).longValue();
            wwff = number(r.get("wwff")).longValue();
            sota = number(r.get("sota")).longValue();
        }
        long waz = cqzCount(scope);
        List<Map<String, Object>> awards = new ArrayList<>();
        awards.add(award("dxcc", "DXCC 实体", "已确认实体满 100 个可申请 DXCC 基础奖",
                dxccConfirmed, 100, "个", "已通联 " + dxccWorked + " 个"));
        awards.add(award("was", "WAS 美国州", "美国 50 州通联收集",
                was, 50, "州", "Worked All States"));
        awards.add(award("waz", "WAZ 分区", "CQ 分区 1–40 收集",
                waz, 40, "区", "Worked All Zones"));
        awards.add(award("iota", "IOTA 岛屿", "100 岛奖里程碑",
                iota, 100, "岛", "Islands on the Air"));
        awards.add(award("vucc", "VUCC 甚高频网格", "6m 及以上波段 4 位网格",
                vucc, 100, "格", "VHF/UHF 网格收集"));
        awards.add(award("grids4", "4 位网格", "Maidenhead 4 位网格去重",
                grids[0], 100, "格", "网格收集里程碑"));
        awards.add(award("grids6", "6 位网格", "Maidenhead 6 位网格去重",
                grids[1], 100, "格", "精细定位网格"));
        awards.add(award("pota", "POTA 公园", "已通联的 POTA 公园编号",
                pota, 25, "个", "Parks on the Air"));
        awards.add(award("wwff", "WWFF 保护区", "已通联的 WWFF 保护区编号",
                wwff, 25, "个", "World Wide Flora & Fauna"));
        awards.add(award("sota", "SOTA 山峰", "已通联的 SOTA 山峰编号",
                sota, 25, "个", "Summits on the Air"));
        out.put("awards", awards);

        // 按波段 DXCC 进度（已通联 / 已确认）
        Map<String, Long> bandWorked = new LinkedHashMap<>();
        for (Map<String, Object> r : qsoMapper.selectMaps(scoped(scope)
                .select("COALESCE(band,'UNKNOWN') AS b", "COUNT(DISTINCT country) AS v")
                .isNotNull("country").ne("country", "").ne("country", "Unknown")
                .groupBy("COALESCE(band,'UNKNOWN')"))) {
            bandWorked.put(String.valueOf(r.get("b")), number(r.get("v")).longValue());
        }
        Map<String, Long> bandConfirmed = new LinkedHashMap<>();
        for (Map<String, Object> r : qsoMapper.selectMaps(scoped(scope)
                .select("COALESCE(band,'UNKNOWN') AS b", "COUNT(DISTINCT country) AS v")
                .isNotNull("country").ne("country", "").ne("country", "Unknown")
                .and(w -> w.isNotNull("confirmed_at").or().eq("qsl_rcvd", "Y")
                        .or().eq("lotw_rcvd", "Y").or().eq("eqsl_rcvd", "Y"))
                .groupBy("COALESCE(band,'UNKNOWN')"))) {
            bandConfirmed.put(String.valueOf(r.get("b")), number(r.get("v")).longValue());
        }
        List<Map<String, Object>> dxccByBand = new ArrayList<>();
        bandWorked.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .limit(8)
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("band", e.getKey());
                    item.put("worked", e.getValue());
                    item.put("confirmed", bandConfirmed.getOrDefault(e.getKey(), 0L));
                    dxccByBand.add(item);
                });
        out.put("dxccByBand", dxccByBand);

        // 6) 成就徽章（12 个，按当前可读数据实时判定）
        List<Map<String, Object>> achievements = new ArrayList<>();
        achievement(achievements, "first_qso", "首通纪念", "完成第一次通联记录", "Connection", total, 1);
        achievement(achievements, "qso_100", "百通纪念", "累计 100 条 QSO", "Medal", total, 100);
        achievement(achievements, "qso_1000", "千通里程碑", "累计 1000 条 QSO", "Trophy", total, 1000);
        achievement(achievements, "dxcc_10", "十国猎手", "通联 10 个 DXCC 实体", "Flag", dxccWorked, 10);
        achievement(achievements, "dxcc_50", "半百实体", "通联 50 个 DXCC 实体", "Aim", dxccWorked, 50);
        achievement(achievements, "dxcc_100", "DXCC 百实体", "确认 100 个 DXCC 实体", "Trophy", dxccConfirmed, 100);
        achievement(achievements, "grid_10", "网格新秀", "收集 10 个 4 位网格", "Grid", grids[0], 10);
        achievement(achievements, "grid_50", "网格大师", "收集 50 个 4 位网格", "Grid", grids[0], 50);
        achievement(achievements, "streak_7", "连续一周", "连续 7 天都有通联", "Timer", longestStreak, 7);
        achievement(achievements, "streak_30", "月度常客", "连续 30 天都有通联", "Calendar", longestStreak, 30);
        achievement(achievements, "continents_6", "六大洲通联", "通联覆盖全部 6 个大洲", "Compass", continentCount, 6);
        achievement(achievements, "lotw_1", "LoTW 互认", "收到 LoTW 确认", "Promotion", lotwRcvd, 1);
        out.put("achievements", achievements);
        return out;
    }

    public Map<String, Object> publicStats() {
        Map<String, Object> m = new HashMap<>();
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getVisibility, "PUBLIC"));
        List<Long> ids = books.stream().map(Logbook::getId).toList();
        m.put("logbooks", (long) books.size());
        m.put("users", userMapper.selectCount(null));
        if (ids.isEmpty()) {
            m.put("qsoTotal", 0L);
            m.put("dxcc", 0L);
            m.put("vucc", 0L);
            m.put("grids4", 0L);
            m.put("grids6", 0L);
            return m;
        }
        m.put("qsoTotal", qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getDeleted, false).in(Qso::getLogbookId, ids)));
        List<Map<String, Object>> dxcc = qsoMapper.selectMaps(new QueryWrapper<Qso>()
                .select("COUNT(DISTINCT country) AS v")
                .eq("deleted", false).in("logbook_id", ids)
                .isNotNull("country").ne("country", "Unknown").ne("country", ""));
        m.put("dxcc", dxcc.isEmpty() ? 0L : number(dxcc.get(0).get("v")).longValue());
        // VUCC：6m 及以上波段的 4 位 Maidenhead 网格去重
        List<Map<String, Object>> vucc = qsoMapper.selectMaps(new QueryWrapper<Qso>()
                .select("COUNT(DISTINCT LEFT(grid,4)) AS v")
                .eq("deleted", false).in("logbook_id", ids)
                .isNotNull("grid").apply("CHAR_LENGTH(grid) >= 4")
                .in("band", List.of("6m", "2m", "70cm", "23cm", "13cm", "9cm", "6cm", "3cm", "1.25m", "33cm")));
        m.put("vucc", vucc.isEmpty() ? 0L : number(vucc.get(0).get("v")).longValue());
        // 公开首页「网格统计」：全部波段的 4 位/6 位网格去重，不再使用 VUCC 口径。
        List<Map<String, Object>> grids4 = qsoMapper.selectMaps(new QueryWrapper<Qso>()
                .select("COUNT(DISTINCT LEFT(grid,4)) AS v")
                .eq("deleted", false).in("logbook_id", ids)
                .isNotNull("grid").apply("CHAR_LENGTH(grid) >= 4"));
        m.put("grids4", grids4.isEmpty() ? 0L : number(grids4.get(0).get("v")).longValue());
        List<Map<String, Object>> grids6 = qsoMapper.selectMaps(new QueryWrapper<Qso>()
                .select("COUNT(DISTINCT LEFT(grid,6)) AS v")
                .eq("deleted", false).in("logbook_id", ids)
                .isNotNull("grid").apply("CHAR_LENGTH(grid) >= 6"));
        m.put("grids6", grids6.isEmpty() ? 0L : number(grids6.get(0).get("v")).longValue());
        return m;
    }
}
