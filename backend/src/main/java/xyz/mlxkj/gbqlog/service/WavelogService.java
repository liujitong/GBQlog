package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.WavelogApiException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.AdifFields;
import xyz.mlxkj.gbqlog.util.Flags;
import xyz.mlxkj.gbqlog.util.DxccNames;
import xyz.mlxkj.gbqlog.util.Texts;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wavelog 兼容 API 的业务实现。
 *
 * <p>控制器只负责按 Wavelog 的 JSON 形状收发，真正的业务全部在这里，并<b>尽量复用</b>
 * 已有服务：导入走 {@link AdifService#importAdif}，导出走 {@link AdifService#exportSlice}，
 * 实体与坐标走 {@link DxccService}，密钥校验走 {@link WavelogAuthService}。</p>
 *
 * <p>站台口径与 Wavelog 对齐：Wavelog 的 {@code station_profile_id} / {@code station_id}
 * 就是本项目的 {@code station.id}；日志簿按执照呼号一本，台站只是簿里的一个 QTH。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WavelogService {

    private final StationMapper stationMapper;
    private final LogbookMapper logbookMapper;
    private final QsoMapper qsoMapper;
    private final AdifService adifService;
    private final DxccService dxccService;
    private final QsoService qsoService;
    private final AccessService accessService;
    private final JdbcTemplate jdbc;
    private final AppProperties props;
    private final DxccNames dxccNames;

    // ------------------------------------------------------------------
    // 台站 / 日志簿
    // ------------------------------------------------------------------

    /** 密钥用户名下的全部台站。 */
    public List<Station> stationsOf(Long userId) {
        return stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .eq(Station::getOwnerUserId, userId)
                .and(w -> w.isNull(Station::getArchived).or().eq(Station::getArchived, false))
                .orderByAsc(Station::getId));
    }

    /**
     * 取台站并校验归属，语义与 Wavelog 的 {@code check_station_against_user} 一致。
     *
     * @return 不属于该用户（或不存在）时返回 {@code null}
     */
    public Station stationOf(Long userId, Long stationId) {
        if (stationId == null) {
            return null;
        }
        Station station = stationMapper.selectById(stationId);
        if (station == null) {
            return null;
        }
        return station.getOwnerUserId() != null && station.getOwnerUserId().equals(userId) ? station : null;
    }

    /**
     * 台站对应的日志簿。
     *
     * <p>V19 之后 {@code logbook.station_id} 上有唯一索引，一个台站只有一本，
     * 因此严格按 {@code station_id} 取一条；取不到返回 {@code null}，
     * 由调用方按业务提示（如「该台站下还没有日志簿」）。</p>
     */
    public Logbook logbookOfStation(Long stationId) {
        if (stationId == null) {
            return null;
        }
        Station station = stationMapper.selectById(stationId);
        String base = LogbookService.baseCallsignOf(station);
        if (base == null) {
            return null;
        }
        return logbookMapper.selectOne(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getCallsign, base)
                .last("LIMIT 1"));
    }

    /** 按公开短链找日志簿。 */
    public Logbook logbookOfSlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return null;
        }
        List<Logbook> list = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getPublicSlug, slug.trim())
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    /** 一批台站对应的日志簿 id。 */
    public List<Long> logbookIdsOf(List<Station> stations) {
        List<Long> out = new ArrayList<>();
        for (Station station : stations) {
            Logbook lb = logbookOfStation(station.getId());
            if (lb != null) {
                out.add(lb.getId());
            }
        }
        return out;
    }

    /** 一批台站的 id，用于把导出/查询限制在这几个台站上。 */
    public List<Long> stationIdsOf(List<Station> stations) {
        List<Long> out = new ArrayList<>();
        for (Station station : stations) {
            if (station.getId() != null) {
                out.add(station.getId());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 导入 / 导出
    // ------------------------------------------------------------------

    /**
     * 导入 ADIF（对应 {@code POST /api/qso}）。
     *
     * @param credential 已认证的调用方
     * @param stationId  Wavelog 的 {@code station_profile_id}
     * @param adif       ADIF 字符串
     */
    public Map<String, Object> importQso(WavelogAuthService.Credential credential, Long stationId, String adif) {
        Station station = stationOf(credential.userId(), stationId);
        if (station == null) {
            throw new WavelogApiException(401, "station id does not belong to the API key owner.");
        }
        Logbook logbook = logbookOfStation(station.getId());
        if (logbook == null) {
            throw new WavelogApiException(400, "该台站下还没有日志簿，请先在 GBQlog 中创建");
        }
        // station_profile_id 是调用方在客户端选定的台站，必须成为这批 QSO 的归属：
        // 之前只拿它找日志簿、QSO 仍按「该呼号最早的台站」落库，导致选南昌远程台
        // 上传的通联全记到东华理工大学（BG2GBQ/5）名下，LoTW 也就按错证书签名了。
        QsoDtos.ImportOptions opts = new QsoDtos.ImportOptions(
                logbook.getId(), true, "wavelog",
                station.getId(), null,
                station.getCallsign(), station.getCallsign(), null, null,
                true);
        var result = adifService.importAdif(adif, logbook.getId(), true, credential.authUser(), opts);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("imported", result.imported());
        out.put("duplicated", result.duplicated());
        out.put("failed", result.failed());
        out.put("messages", result.messages());
        return out;
    }

    /**
     * 增量导出 ADIF（对应 {@code POST /api/get_contacts_adif}）。
     *
     * @param stations 已确认属于密钥所有者的台站
     */
    public AdifService.AdifSlice exportAdif(List<Station> stations, long afterId, int limit, String band) {
        return adifService.exportSlice(logbookIdsOf(stations), stationIdsOf(stations), afterId, limit, band);
    }

    /** 增量导出的 JSON 形态，用于 {@code output_format=json}。 */
    public record JsonSlice(int exported, long lastId, List<Map<String, Object>> rows) {
    }

    /**
     * 增量导出为「ADIF 字段名 → 值」的对象数组。
     *
     * @param fields 需要返回的字段；{@code null} 表示返回全部
     */
    public JsonSlice exportJson(List<Station> stations, long afterId, int limit, String band,
                                List<String> fields) {
        List<Long> logbookIds = logbookIdsOf(stations);
        List<Long> stationIds = stationIdsOf(stations);
        if (logbookIds.isEmpty()) {
            return new JsonSlice(0, afterId, List.of());
        }
        int capped = Math.min(Math.max(limit, 1), 50000);
        List<Qso> list = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                .in(!stationIds.isEmpty(), Qso::getStationId, stationIds)
                .gt(Qso::getId, afterId)
                .eq(band != null && !band.isBlank(), Qso::getBand, band)
                .orderByAsc(Qso::getId)
                .last("LIMIT " + capped));
        List<String> use = fields == null || fields.isEmpty() ? List.copyOf(AdifFields.ALL) : fields;
        List<Map<String, Object>> rows = new ArrayList<>(list.size());
        long lastId = afterId;
        for (Qso q : list) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (String f : use) {
                row.put(f, AdifFields.value(q, f));
            }
            rows.add(row);
            lastId = Math.max(lastId, q.getId());
        }
        return new JsonSlice(rows.size(), lastId, rows);
    }

    // ------------------------------------------------------------------
    // 统计
    // ------------------------------------------------------------------

    /**
     * 仪表盘口径的统计（对应 {@code GET /api/statistics/{key}}）。
     *
     * <p>时间边界按 UTC 计算，与库里 {@code qso_time_utc} 的存储口径一致。</p>
     */
    public Map<String, Object> statistics(Long userId) {
        var now = Times.now();
        var todayStart = now.toLocalDate().atStartOfDay();
        var monthStart = now.toLocalDate().withDayOfMonth(1).atStartOfDay();
        var yearStart = LocalDate.of(now.getYear(), 1, 1).atStartOfDay();

        long total = countForUser(userId, null);
        long today = countForUser(userId, todayStart);
        long month = countForUser(userId, monthStart);
        long year = countForUser(userId, yearStart);

        // Wavelog 返回的键名大小写就是这么不统一（Today 大写、其余小写），照抄才能被客户端解析
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("Today", today);
        out.put("total_qsos", total);
        out.put("month_qsos", month);
        out.put("year_qsos", year);
        return out;
    }

    private long countForUser(Long userId, java.time.LocalDateTime since) {
        String sql = "SELECT COUNT(*) FROM qso q"
                + " JOIN logbook l ON q.logbook_id = l.id"
                + " JOIN station s ON l.station_id = s.id"
                + " WHERE s.owner_user_id = ? AND q.deleted = FALSE"
                + (since == null ? "" : " AND q.qso_time_utc >= ?");
        Long n = since == null
                ? jdbc.queryForObject(sql, Long.class, userId)
                : jdbc.queryForObject(sql, Long.class, userId, since);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 呼号是否出现在该日志簿（对应 {@code logbook_check_callsign}）。 */
    public boolean callsignWorked(Long logbookId, String callsign, String band) {
        String call = Texts.upper(callsign);
        if (call == null) {
            return false;
        }
        return qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getCallsign, call)
                .eq(band != null && !band.isBlank(), Qso::getBand, band)) > 0;
    }

    /**
     * 网格是否通联过（对应 {@code logbook_check_grid}）。
     *
     * @param cnfm 需要区分确认状态时传非空（如 {@code "L"} 表示 LoTW），返回
     *             {@code Confirmed} / {@code Worked}；不传只返回 {@code Found} / {@code Not Found}
     */
    public String gridResult(Long logbookId, String grid, String band, String cnfm) {
        String prefix = Texts.upper(grid);
        if (prefix == null) {
            return "Not Found";
        }
        // 只保留网格合法字符，避免 % _ 被当成通配符
        prefix = prefix.replaceAll("[^A-Z0-9]", "");
        if (prefix.isEmpty()) {
            return "Not Found";
        }
        List<Qso> hits = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .likeRight(Qso::getGrid, prefix)
                .eq(band != null && !band.isBlank(), Qso::getBand, band));
        if (hits.isEmpty()) {
            return "Not Found";
        }
        if (cnfm == null || cnfm.isBlank()) {
            return "Found";
        }
        for (Qso q : hits) {
            if (isConfirmed(q, cnfm)) {
                return "Confirmed";
            }
        }
        return "Worked";
    }

    private boolean isConfirmed(Qso q, String cnfm) {
        String type = cnfm.trim().toUpperCase(Locale.ROOT);
        return switch (type) {
            case "L" -> "Y".equalsIgnoreCase(q.getLotwRcvd());
            case "E" -> "Y".equalsIgnoreCase(q.getEqslRcvd());
            case "Q" -> "Y".equalsIgnoreCase(q.getQslRcvd());
            default -> "Y".equalsIgnoreCase(q.getQslRcvd()) || "Y".equalsIgnoreCase(q.getLotwRcvd());
        };
    }

    /**
     * 呼号查询（对应 {@code /api/lookup}）：只给 DXCC、经纬度、CQ 区与历史信息，
     * 不返回他人日志内容。
     */
    public Map<String, Object> lookup(Long userId, String callsign) {
        String call = Texts.upper(callsign);
        Map<String, Object> out = new LinkedHashMap<>();
        if (call == null) {
            out.put("callsign", "");
            return out;
        }
        DxccService.DxccInfo info = dxccService.resolve(call);
        boolean unknown = "Unknown".equals(info.entity());

        out.put("callsign", call);
        out.put("dxcc", unknown ? false : info.entity());
        out.put("dxcc_id", info.code() == null ? -1 : info.code());
        out.put("dxcc_lat", info.latitude() == null ? "" : info.latitude().toPlainString());
        out.put("dxcc_long", info.longitude() == null ? "" : info.longitude().toPlainString());
        out.put("dxcc_cqz", info.cqZone() == null ? "" : info.cqZone());
        out.put("dxcc_flag", info.flag() == null ? "" : info.flag());
        out.put("cont", info.continent() == null ? "" : info.continent());
        out.put("state", info.province() == null ? "" : info.province());

        // 历史里最近一条同呼号记录，补上姓名/网格/QTH 这类"我方记过的"信息
        Qso last = lastQsoWith(userId, call);
        out.put("name", last == null ? "" : Texts.orEmpty(last.getName()));
        out.put("gridsquare", last == null ? "" : Texts.orEmpty(last.getGrid()));
        out.put("location", last == null ? "" : Texts.orEmpty(last.getQth()));
        out.put("iota_ref", last == null ? "" : Texts.orEmpty(last.getIota()));
        out.put("qsl_manager", last == null ? "" : Texts.orEmpty(last.getQslVia()));
        out.put("us_county", last == null ? "" : Texts.orEmpty(last.getCnty()));
        out.put("workedBefore", last != null);
        out.put("lotw_member", last != null && "Y".equalsIgnoreCase(last.getLotwRcvd()));
        out.put("suffix_slash", call.contains("/") ? call.substring(call.indexOf('/')) : "");
        return out;
    }

    private Qso lastQsoWith(Long userId, String callsign) {
        List<Long> logbookIds = logbookIdsOf(stationsOf(userId));
        if (logbookIds.isEmpty()) {
            return null;
        }
        List<Qso> list = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                .eq(Qso::getCallsign, callsign)
                .orderByDesc(Qso::getQsoTimeUtc)
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    // ------------------------------------------------------------------
    // 台站信息（对应 station_info）
    // ------------------------------------------------------------------

    /** 台站信息数组，字段名照抄 Wavelog。 */
    public List<Map<String, Object>> stationInfo(Long userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Station station : stationsOf(userId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("station_id", station.getId());
            m.put("station_profile_name", station.getName());
            m.put("station_gridsquare", Texts.orEmpty(station.getGrid()));
            m.put("station_callsign", Texts.orEmpty(station.getCallsign()));
            m.put("station_active", null);
            m.put("station_uuid", null);
            m.put("station_city", Texts.orEmpty(station.getQth()));
            m.put("station_iota", Texts.orEmpty(station.getIota()));
            m.put("station_sota", null);
            m.put("station_wwff", null);
            m.put("station_pota", null);
            m.put("station_sig", null);
            m.put("station_sig_info", null);
            // 老版本迁移过来的台站可能没有 country（老库没有这一列），
            // 这里按呼号反解一次，否则 station_flag 会退化成 🌐、DXCC 也是空的
            String country = Texts.hasText(station.getCountry())
                    ? DxccService.canonicalEntity(station.getCountry())
                    : dxccService.resolve(Texts.orEmpty(station.getCallsign())).entity();
            m.put("station_dxcc", station.getDxcc() == null ? dxccService.codeOf(country) : station.getDxcc());
            m.put("station_cnty", null);
            m.put("station_cq", station.getCqZone());
            m.put("station_itu", station.getItuZone());
            m.put("station_state", Texts.orEmpty(station.getState()));
            m.put("station_country", Texts.orEmpty(dxccNames.en(country)));
            // 额外字段：GBQlog 的旗帜与经纬度，Wavelog 客户端不认识会自动忽略
            m.put("station_flag", Flags.ofEntity(country));
            m.put("station_lat", station.getLatitude() == null ? null : station.getLatitude().toPlainString());
            m.put("station_lng", station.getLongitude() == null ? null : station.getLongitude().toPlainString());
            out.add(m);
        }
        return out;
    }

    /** 版本号，供 {@code /api/version} 使用。 */
    public String version() {
        return props.getVersion();
    }

    /** 按主键集合导出 ADIF（v2 的 {@code format=adif} 用，保持 v1 的同一套序列化）。 */
    public AdifService.AdifSlice exportByIds(List<Long> qsoIds, AuthUser user) {
        if (qsoIds == null || qsoIds.isEmpty()) {
            return new AdifService.AdifSlice(0, 0, "");
        }
        List<Qso> list = qsoMapper.selectBatchIds(qsoIds);
        if (user != null && !user.isAdmin()) {
            list.removeIf(q -> !canReadQso(q, user));
        }
        list.sort(java.util.Comparator.comparing(Qso::getId));
        StringBuilder sb = new StringBuilder(adifService.adifHeader());
        long lastId = 0;
        for (Qso q : list) {
            sb.append(adifService.adifRecord(q));
            lastId = Math.max(lastId, q.getId());
        }
        return new AdifService.AdifSlice(list.size(), lastId, sb.toString());
    }

    // ------------------------------------------------------------------
    // REST v2 用的 QSO 读写
    // ------------------------------------------------------------------

    /** v2 的 QSO 列表：按条件过滤并分页（stationIds 非空时只返回这些台站的记录）。 */
    public List<Qso> qsoList(List<Long> logbookIds, List<Long> stationIds, String callsign, String band,
                             String mode, long sinceId, int perPage, int offset, boolean ascending, AuthUser user) {
        if (logbookIds.isEmpty()) {
            return List.of();
        }
        var wrapper = Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                .in(stationIds != null && !stationIds.isEmpty(), Qso::getStationId, stationIds)
                .eq(callsign != null && !callsign.isBlank(), Qso::getCallsign, Texts.upper(callsign))
                .eq(band != null && !band.isBlank(), Qso::getBand, band)
                .eq(mode != null && !mode.isBlank(), Qso::getMode, Texts.upper(mode))
                .gt(sinceId > 0, Qso::getId, sinceId);
        applyVisibility(wrapper, user, logbookIds);
        return qsoMapper.selectList(wrapper
                .orderBy(true, ascending, Qso::getId)
                .last("LIMIT " + perPage + " OFFSET " + offset));
    }

    /** v2 的 QSO 总数（同过滤条件），用于分页元信息。 */
    public long countQso(List<Long> logbookIds, List<Long> stationIds, String callsign, String band,
                         String mode, long sinceId, AuthUser user) {
        if (logbookIds.isEmpty()) {
            return 0;
        }
        var wrapper = Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                .in(stationIds != null && !stationIds.isEmpty(), Qso::getStationId, stationIds)
                .eq(callsign != null && !callsign.isBlank(), Qso::getCallsign, Texts.upper(callsign))
                .eq(band != null && !band.isBlank(), Qso::getBand, band)
                .eq(mode != null && !mode.isBlank(), Qso::getMode, Texts.upper(mode))
                .gt(sinceId > 0, Qso::getId, sinceId);
        applyVisibility(wrapper, user, logbookIds);
        return qsoMapper.selectCount(wrapper);
    }

    /** 取一条属于该用户的 QSO，找不到返回 {@code null}。 */
    public Qso qsoOf(AuthUser user, Long qsoId) {
        Qso qso = qsoMapper.selectById(qsoId);
        if (qso == null) {
            return null;
        }
        Logbook logbook = logbookMapper.selectById(qso.getLogbookId());
        if (logbook == null) {
            return null;
        }
        return canReadQso(qso, user) ? qso : null;
    }

    /** v2 的 QSO 输出字段名（照 Wavelog 的 read_only_fields + editable_fields）。 */
    /** 有操作员成员关系的簿只返回本人 QSO；超级管理员/访客/管理员看全量。 */
    private void applyVisibility(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Qso> w,
                                 AuthUser user, List<Long> logbookIds) {
        if (user == null || user.isAdmin()) {
            return;
        }
        boolean anyOperator = logbookIds.stream()
                .anyMatch(id -> "OPERATOR".equals(accessService.role(id, user)));
        if (anyOperator) {
            w.eq(Qso::getOperatorUserId, user.id());
        }
    }

    private boolean canReadQso(Qso q, AuthUser user) {
        if (user == null) {
            return false;
        }
        if (user.isAdmin()) {
            return true;
        }
        return !"OPERATOR".equals(accessService.role(q.getLogbookId(), user))
                || user.id().equals(q.getOperatorUserId());
    }

    public Map<String, Object> formatQso(Qso q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", q.getId());
        m.put("station_id", stationIdOf(q));
        m.put("qso_date", q.getQsoTimeUtc() == null ? null
                : q.getQsoTimeUtc().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        m.put("mode", q.getMode());
        m.put("submode", q.getSubmode());
        m.put("freq", q.getFreqMhz() == null ? null : q.getFreqMhz().stripTrailingZeros().toPlainString());
        m.put("freq_rx", q.getFreqRxMhz() == null ? null : q.getFreqRxMhz().stripTrailingZeros().toPlainString());
        m.put("call", q.getCallsign());
        m.put("band", q.getBand());
        m.put("band_rx", null);
        m.put("rst_sent", q.getRstSent());
        m.put("rst_rcvd", q.getRstRecv());
        m.put("gridsquare", q.getGrid());
        m.put("name", q.getName());
        m.put("comment", q.getRemark());
        m.put("notes", q.getNotes());
        m.put("qth", q.getQth());
        m.put("prop_mode", q.getPropMode());
        m.put("sat_name", xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(q.getSatName()));
        m.put("sat_mode", q.getSatMode());
        m.put("sota_ref", q.getSotaRef());
        m.put("pota_ref", q.getPotaRef());
        m.put("wwff_ref", q.getWwffRef());
        m.put("iota", q.getIota());
        m.put("sig", null);
        m.put("sig_info", null);
        m.put("darc_dok", null);
        m.put("state", q.getState());
        m.put("cnty", q.getCnty());
        m.put("cqz", q.getCqz());
        m.put("ituz", q.getItuz());
        m.put("qsl_via", q.getQslVia());
        m.put("srx", q.getSrx());
        m.put("stx", q.getStx());
        return m;
    }

    private Long stationIdOf(Qso q) {
        if (q.getStationId() != null) {
            return q.getStationId();
        }
        Logbook logbook = logbookMapper.selectById(q.getLogbookId());
        return logbook == null ? null : logbook.getStationId();
    }

    /** v2 删除，复用 {@link QsoService#delete}。 */
    public void deleteQso(Long qsoId, WavelogAuthService.Credential credential) {
        qsoService.delete(qsoId, credential.authUser());
    }
}