package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Callsigns;
import xyz.mlxkj.gbqlog.util.GridUtil;
import xyz.mlxkj.gbqlog.util.Texts;
import xyz.mlxkj.gbqlog.util.DxccNames;

import static xyz.mlxkj.gbqlog.util.Texts.hasText;

import java.math.BigDecimal;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class StationService {

    private final StationMapper stationMapper;
    private final QsoMapper qsoMapper;
    private final CallsignMapper callsignMapper;
    private final LogbookMapper logbookMapper;
    private final DxccService dxccService;
    private final AuditService auditService;
    private final LogbookService logbookService;
    private final DxccNames dxccNames;
    private final AccessService accessService;

    /** 给返回给前端的台站补上标准中文实体名（库内仍是 cty.dat 的写法）。 */
    private Station enrich(Station station) {
        if (station != null) {
            station.setCountryZh(dxccNames.zh(station.getCountry()));
            station.setCountryEn(dxccNames.en(station.getCountry()));
            station.setFlag(xyz.mlxkj.gbqlog.util.Flags.ofEntity(station.getCountry()));
            String iso = xyz.mlxkj.gbqlog.util.Flags.iso2Of(station.getCountry());
            station.setFlagIso2(iso == null ? null : iso.toLowerCase(java.util.Locale.ROOT));
        }
        return station;
    }

    public List<Station> list(AuthUser user) {
        return list(user, false);
    }

    public List<Station> list(AuthUser user, boolean includeArchived) {
        var query = Wrappers.<Station>lambdaQuery().orderByAsc(Station::getId);
        if (!includeArchived) {
            query.and(w -> w.isNull(Station::getArchived).or().eq(Station::getArchived, false));
        }
        List<Station> all = stationMapper.selectList(query);
        List<Station> list = new java.util.ArrayList<>();
        for (Station st : all) {
            if (canReadStation(st, user)) {
                list.add(st);
            }
        }
        list.forEach(this::enrich);
        return list;
    }

    /** 台站归属人、同呼号日志簿超级管理员、全局管理员可读写；同簿操作员/访客可读。 */
    private boolean canReadStation(Station st, AuthUser user) {
        if (user == null) {
            return false;
        }
        if (user.isAdmin() || user.id().equals(st.getOwnerUserId())) {
            return true;
        }
        Logbook lb = logbookByCallsign(baseCallsign(st.getCallsign()));
        return lb != null && accessService.canRead(lb.getId(), user);
    }

    private boolean canManageStation(Station st, AuthUser user) {
        if (user == null) {
            return false;
        }
        if (user.isAdmin() || user.id().equals(st.getOwnerUserId())) {
            return true;
        }
        Logbook lb = logbookByCallsign(baseCallsign(st.getCallsign()));
        return lb != null && accessService.canManage(lb.getId(), user);
    }

    private Logbook logbookByCallsign(String callsign) {
        if (!hasText(callsign)) {
            return null;
        }
        return logbookMapper.selectOne(Wrappers.<Logbook>lambdaQuery()
                .eq(Logbook::getCallsign, callsign).last("LIMIT 1"));
    }

    private String baseCallsign(String callsign) {
        return callsign == null ? null : xyz.mlxkj.gbqlog.util.Callsigns.of(callsign).base();
    }

    public Station get(Long id, AuthUser user) {
        Station station = stationMapper.selectById(id);
        if (station == null) {
            throw BizException.notFound("台站");
        }
        if (!canReadStation(station, user)) {
            throw BizException.forbidden("无权访问该台站");
        }
        return enrich(station);
    }

    @Transactional
    public Station create(DomainDtos.StationRequest req, AuthUser user) {
        if (user == null || user.isVisitor()) {
            throw BizException.forbidden("访客不能创建台站");
        }
        Callsigns.Affix affix = split(req);
        Callsign bound = resolveBoundCallsign(affix.base(), user);
        Station station = new Station();
        station.setOwnerUserId(user.isAdmin() ? user.id()
                : (bound.getUserId() != null ? bound.getUserId() : user.id()));
        station.setCallsignId(bound.getId());
        apply(station, req, affix);
        stationMapper.insert(station);
        auditService.log("STATION_CREATE", "station", station.getId(), affix.full());
        // 一个台站一本日志簿：建台站即建簿，之后 QSO 的台站元数据才与簿对得上
        logbookService.ensureForStation(station, user);
        return enrich(station);
    }

    @Transactional
    public Station update(Long id, DomainDtos.StationRequest req, AuthUser user) {
        Station station = get(id, user);
        if (!canManageStation(station, user)) {
            throw BizException.forbidden("只有台站归属人或日志簿超级管理员可修改台站");
        }
        Callsigns.Affix affix = split(req);
        Callsign bound = resolveBoundCallsign(affix.base(), user);
        station.setCallsignId(bound.getId());
        apply(station, req, affix);
        stationMapper.updateById(station);
        auditService.log("STATION_UPDATE", "station", id, affix.full());
        return enrich(station);
    }

    /**
     * 按执照呼号本体匹配绑定关系。
     *
     * <p>前后缀（{@code /5}、{@code /P}）只是台站上的操作配置，不参与绑定校验——
     * 否则换一个地方操作就得重新走一遍呼号配置。</p>
     */
    private Callsign resolveBoundCallsign(String baseCallsign, AuthUser user) {
        Callsign bound = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, baseCallsign));
        if (bound == null) {
            throw new BizException(400, "呼号 " + baseCallsign
                    + " 尚未配置到任何账号，请先由系统管理员在「资源 - 呼号」中添加");
        }
        if (!user.isAdmin() && !user.id().equals(bound.getUserId())) {
            Logbook lb = logbookByCallsign(bound.getCallsign());
            if (lb == null || !accessService.canManage(lb.getId(), user)) {
                throw new BizException(403, "只能使用自己账号绑定或自己管理的呼号");
            }
        }
        return bound;
    }

    /**
     * 呼号归属转移：把该呼号下的台站全部改到新账号名下。
     *
     * <p>匹配口径按「本体」而不是完整呼号：{@code N0CALL/5} 与 {@code N0CALL/P}
     * 都是同一个呼号的台站，转移归属时一个都不能漏。老数据还没跑过 V14 拆分时
     * {@code base_callsign} 为空，退回按完整呼号前缀匹配。</p>
     *
     * @return 受影响的台站数
     */
    @Transactional
    public long transferOwner(Long callsignId, String baseCallsign, Long newUserId) {
        if (newUserId == null || !hasText(baseCallsign)) {
            return 0;
        }
        int rows = stationMapper.update(null, Wrappers.<Station>lambdaUpdate()
                .and(w -> w.eq(Station::getBaseCallsign, baseCallsign)
                        .or(inner -> inner.eq(callsignId != null, Station::getCallsignId, callsignId)
                                .likeRight(Station::getCallsign, baseCallsign)))
                .set(Station::getOwnerUserId, newUserId)
                .set(Station::getUpdatedAt, Times.now()));
        return rows;
    }

    @Transactional
    public Station setArchived(Long id, boolean archived, AuthUser user) {
        Station station = get(id, user);
        if (!canManageStation(station, user)) {
            throw BizException.forbidden("只有台站归属人或日志簿超级管理员可折叠台站");
        }
        station.setArchived(archived);
        stationMapper.updateById(station);
        auditService.log(archived ? "STATION_ARCHIVE" : "STATION_UNARCHIVE", "station", id, station.getCallsign());
        return station;
    }

    @Transactional
    public void delete(Long id, AuthUser user) {
        Station station = get(id, user);
        if (!canManageStation(station, user)) {
            throw BizException.forbidden("只有台站归属人或日志簿超级管理员可删除台站");
        }
        long logbooks = logbookMapper.selectCount(Wrappers.<Logbook>lambdaQuery().eq(Logbook::getStationId, id));
        if (logbooks > 0) {
            throw new BizException(400, "该台站下仍有日志簿，请先删除或转移日志簿");
        }
        long qsos = qsoMapper.selectCount(Wrappers.<xyz.mlxkj.gbqlog.domain.entity.Qso>lambdaQuery()
                .eq(xyz.mlxkj.gbqlog.domain.entity.Qso::getStationId, id));
        if (qsos > 0) {
            throw new BizException(400, "该台站下仍有 " + qsos + " 条 QSO，请使用折叠而不是删除");
        }
        stationMapper.deleteById(station.getId());
        auditService.log("STATION_DELETE", "station", id, station.getCallsign());
    }

    private void apply(Station station, DomainDtos.StationRequest req, Callsigns.Affix affix) {
        station.setName(req.name().trim());
        station.setBaseCallsign(affix.base());
        station.setCallsignPrefix(affix.prefix());
        station.setCallsignSuffix(affix.suffix());
        station.setCallsign(affix.full());
        station.setGrid(req.grid() == null ? null : req.grid().trim().toUpperCase(Locale.ROOT));
        BigDecimal lat = req.latitude();
        BigDecimal lon = req.longitude();
        if ((lat == null || lon == null) && station.getGrid() != null) {
            double[] ll = GridUtil.toLatLon(station.getGrid());
            if (ll != null) {
                lat = BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP);
                lon = BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP);
            }
        }
        station.setLatitude(lat);
        station.setLongitude(lon);
        if (station.getGrid() == null && lat != null && lon != null) {
            station.setGrid(GridUtil.fromLatLon(lat, lon));
        }
        station.setQth(req.qth());
        station.setNote(req.note());
        // 省/州与 IOTA 会参与 LoTW 的签名串，必须能录入
        station.setState(req.state());
        station.setIota(req.iota());
        station.setPotaRef(req.potaRef() == null || req.potaRef().isBlank() ? null : req.potaRef().trim().toUpperCase(java.util.Locale.ROOT));
        station.setDefaultDeviceId(req.defaultDeviceId());
        // 用完整呼号解析：带 /5 这类后缀时，省级行政区要按后缀所在分区判定
        DxccService.DxccInfo info = dxccService.resolve(affix.full());
        station.setCountry(info.entity());
        station.setDxcc(info.code());
        station.setCqZone(req.cqZone() != null ? req.cqZone() : info.cqZone());
        station.setItuZone(req.ituZone() != null ? req.ituZone() : info.ituZone());
        // 中国台站按呼号分区号/后缀判定省级行政区，ADIF STATE 与 LoTW 签名串都要用
        if (!hasText(station.getState()) && info.province() != null) {
            station.setState(info.province());
        }
        // 中国省份对应 TQSL config.xml 的 ITU/CQ zonemap（如黑龙江 33/24）
        if (Integer.valueOf(318).equals(station.getDxcc())) {
            var zone = xyz.mlxkj.gbqlog.util.ChinaProvinces.chooseZone(
                    station.getState(), station.getItuZone(), station.getCqZone());
            if (zone != null) {
                station.setItuZone(zone.itu());
                station.setCqZone(zone.cq());
            }
        }
        station.setUpdatedAt(Times.now());
    }

    /**
     * 从台站请求里拆出「执照呼号本体 + 前缀 + 后缀」。
     *
     * <p>新界面会分开传 {@code baseCallsign}；老界面只有 {@code callsign} 一个字段，
     * 这时从完整呼号里剥——{@code N0CALL/5} 拆成本体 {@code N0CALL} 与后缀 {@code /5}，
     * 保证老数据升级后呼号不变。</p>
     */
    private static Callsigns.Affix split(DomainDtos.StationRequest req) {
        String full = Texts.upper(req.callsign());
        String base = Texts.hasText(req.baseCallsign()) ? Texts.upper(req.baseCallsign()) : Texts.baseCallsign(full);
        // 新版表单会显式传 baseCallsign/prefix/suffix：此时空后缀就是“不加后缀”，
        // 不能再从派生的 callsign 里剥，否则 VR2/BG2GBQ 会被误当成 /BG2GBQ 后缀。
        boolean explicit = Texts.hasText(req.baseCallsign())
                || Texts.hasText(req.callsignPrefix())
                || Texts.hasText(req.callsignSuffix());
        String suffix = Texts.hasText(req.callsignSuffix()) ? req.callsignSuffix()
                : (explicit ? null : Texts.suffixOf(full));
        return new Callsigns.Affix(base,
                Texts.normalizePrefix(req.callsignPrefix()),
                Texts.normalizeSuffix(suffix));
    }
}