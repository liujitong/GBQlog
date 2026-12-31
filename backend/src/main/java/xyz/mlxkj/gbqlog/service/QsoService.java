package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.ChinaProvinces;
import xyz.mlxkj.gbqlog.util.Flags;
import xyz.mlxkj.gbqlog.util.GridUtil;
import xyz.mlxkj.gbqlog.util.DxccNames;

import static xyz.mlxkj.gbqlog.util.Texts.hasText;
import static xyz.mlxkj.gbqlog.util.Texts.lower;
import static xyz.mlxkj.gbqlog.util.Texts.nvl;
import static xyz.mlxkj.gbqlog.util.Texts.trimTo;
import static xyz.mlxkj.gbqlog.util.Texts.upper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class QsoService {

    private final QsoMapper qsoMapper;
    private final LogbookMapper logbookMapper;
    private final StationMapper stationMapper;
    private final DeviceMapper deviceMapper;
    private final AppUserMapper userMapper;
    private final CallsignMapper callsignMapper;
    private final AccessService accessService;
    private final DxccService dxccService;
    private final RefDataService refDataService;
    private final QsoTokenService tokenService;
    private final AuditService auditService;
    private final DxccNames dxccNames;
    private final xyz.mlxkj.gbqlog.mapper.QslCardMapper qslCardMapper;
    private final SubdivisionService subdivisionService;

    public PageResult<QsoDtos.QsoView> page(Long logbookId, QsoDtos.QsoFilter f, AuthUser user) {
        accessService.requireRead(logbookId, user);
        LambdaQueryWrapper<Qso> w = buildQuery(logbookId, f);
        if (accessService.OPERATOR.equals(accessService.role(logbookId, user))) {
            w.eq(Qso::getOperatorUserId, user.id());
        }
        int size = Math.min(Math.max(f.size(), 1), 500);
        Page<Qso> page = new Page<>(Math.max(f.page(), 1), size);
        Page<Qso> result = qsoMapper.selectPage(page, w);
        return PageResult.of(toViews(result.getRecords()), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 按与列表一致的筛选条件导出 CSV（Excel 可直接打开）。
     * 携带 UTF-8 BOM，避免中文在 Excel 中乱码。
     */
    public byte[] exportCsv(Long logbookId, QsoDtos.QsoFilter f, AuthUser user) {
        accessService.requireRead(logbookId, user);
        LambdaQueryWrapper<Qso> w = buildQuery(logbookId, f);
        if (accessService.OPERATOR.equals(accessService.role(logbookId, user))) {
            w.eq(Qso::getOperatorUserId, user.id());
        }
        w.last("LIMIT 100000");
        List<Qso> list = qsoMapper.selectList(w);
        // CSV 库：https://commons.apache.org/proper/commons-csv/
        // 统一处理逗号、引号、换行转义；表头与每条记录必须使用同一顺序，否则 Excel 会错位。
        StringBuilder sb = new StringBuilder("\uFEFF");
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader(CSV_HEADER)
                .build();
        try (CSVPrinter printer = new CSVPrinter(sb, format)) {
            for (Qso q : list) {
                printer.printRecord((Object[]) csvValues(q));
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("CSV 导出失败", e);
        }
        auditService.log("QSO_EXPORT_CSV", "logbook", logbookId, "导出 " + list.size() + " 条");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** CSV 表头。字段名使用 ADIF/日志交换领域常见大写名，方便 Excel/脚本直接读取。 */
    static final String[] CSV_HEADER = {
            "CALL", "QSO_DATE", "TIME_ON_UTC", "BAND", "FREQ_MHZ", "MODE", "SUBMODE",
            "RST_SENT", "RST_RCVD", "TX_POWER", "GRID", "MY_GRID", "MY_LAT", "MY_LON",
            "COUNTRY", "COUNTRY_ZH", "COUNTRY_EN", "DXCC", "SUBDIVISION", "STATE", "CNTY",
            "CQZ", "ITUZ", "IOTA", "SOTA", "POTA", "WWFF",
            "QSL_SENT", "QSL_SENT_VIA", "QSL_SENT_DATE", "QSL_RCVD", "QSL_RCVD_VIA", "QSL_RCVD_DATE",
            "LOTW_SENT", "LOTW_RCVD", "EQSL_SENT", "EQSL_RCVD",
            "STATION_CALLSIGN", "OPERATOR", "QTH", "NAME", "EMAIL", "REMARK"
    };

    private String[] csvValues(Qso q) {
        LocalDateTime t = q.getQsoTimeUtc();
        return new String[]{
                csvText(q.getCallsign()),
                t == null ? "" : t.toLocalDate().toString(),
                t == null ? "" : t.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")),
                csvText(q.getBand()),
                q.getFreqMhz() == null ? "" : q.getFreqMhz().stripTrailingZeros().toPlainString(),
                csvText(q.getMode()), csvText(q.getSubmode()), csvText(q.getRstSent()), csvText(q.getRstRecv()),
                q.getTxPower() == null ? "" : q.getTxPower().stripTrailingZeros().toPlainString(),
                csvText(q.getGrid()), csvText(q.getMyGrid()),
                q.getMyLat() == null ? "" : q.getMyLat().toPlainString(),
                q.getMyLon() == null ? "" : q.getMyLon().toPlainString(),
                csvText(q.getCountry()), csvText(dxccNames.zh(q.getCountry())), csvText(dxccNames.en(q.getCountry())),
                q.getDxcc() == null ? "" : q.getDxcc().toString(),
                csvText(q.getSubdivision()), csvText(q.getState()), csvText(q.getCnty()),
                q.getCqz() == null ? "" : q.getCqz().toString(),
                q.getItuz() == null ? "" : q.getItuz().toString(),
                csvText(q.getIota()), csvText(q.getSotaRef()), csvText(q.getPotaRef()), csvText(q.getWwffRef()),
                csvText(q.getQslSent()), csvText(q.getQslSentVia()),
                q.getQslSentDate() == null ? "" : q.getQslSentDate().toString(),
                csvText(q.getQslRcvd()), csvText(q.getQslRcvdVia()),
                q.getQslRcvdDate() == null ? "" : q.getQslRcvdDate().toString(),
                csvText(q.getLotwSent()), csvText(q.getLotwRcvd()), csvText(q.getEqslSent()), csvText(q.getEqslRcvd()),
                csvText(q.getStationCallsign()), csvText(q.getOperatorCallsign()),
                csvText(q.getQth()), csvText(q.getName()), csvText(q.getEmail()), csvText(q.getRemark())
        };
    }

    private static String csvText(String s) {
        return s == null ? "" : s;
    }



    private LambdaQueryWrapper<Qso> buildQuery(Long logbookId, QsoDtos.QsoFilter f) {
        LambdaQueryWrapper<Qso> w = Wrappers.<Qso>lambdaQuery().eq(Qso::getLogbookId, logbookId);
        if (hasText(f.callsign())) {
            w.like(Qso::getCallsign, f.callsign().trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(f.band())) {
            w.eq(Qso::getBand, f.band());
        }
        if (hasText(f.mode())) {
            w.eq(Qso::getMode, f.mode());
        }
        if (f.start() != null) {
            w.ge(Qso::getQsoTimeUtc, f.start());
        }
        if (f.end() != null) {
            w.le(Qso::getQsoTimeUtc, f.end());
        }
        if (hasText(f.qslSent())) {
            w.eq(Qso::getQslSent, f.qslSent());
        }
        if (hasText(f.qslRcvd())) {
            w.eq(Qso::getQslRcvd, f.qslRcvd());
        }
        if (Boolean.TRUE.equals(f.hideCardSent())) {
            w.and(q -> q.isNull(Qso::getQslSent).or().ne(Qso::getQslSent, "Y"));
        }
        if (f.operatorId() != null) {
            w.eq(Qso::getOperatorUserId, f.operatorId());
        }
        if (hasText(f.keyword())) {
            String kw = f.keyword().trim();
            w.and(q -> q.like(Qso::getCallsign, kw).or().like(Qso::getGrid, kw)
                    .or().like(Qso::getQth, kw).or().like(Qso::getName, kw)
                    .or().like(Qso::getRemark, kw));
        }
        switch (f.sort() == null ? "time_desc" : f.sort()) {
            case "time_asc" -> w.orderByAsc(Qso::getQsoTimeUtc);
            case "callsign" -> w.orderByAsc(Qso::getCallsign);
            case "band" -> w.orderByAsc(Qso::getBand).orderByDesc(Qso::getQsoTimeUtc);
            default -> w.orderByDesc(Qso::getQsoTimeUtc).orderByDesc(Qso::getId);
        }
        return w;
    }

    public Qso getEntity(Long id, AuthUser user) {
        Qso qso = qsoMapper.selectById(id);
        if (qso == null) {
            throw BizException.notFound("通联记录");
        }
        accessService.requireRead(qso.getLogbookId(), user);
        if (accessService.OPERATOR.equals(accessService.role(qso.getLogbookId(), user))
                && !user.id().equals(qso.getOperatorUserId())) {
            throw BizException.forbidden("只能访问自己录入的通联");
        }
        return qso;
    }

    public QsoDtos.QsoView get(Long id, AuthUser user) {
        return toViews(List.of(getEntity(id, user))).get(0);
    }

    @Transactional
    public QsoDtos.QsoView create(QsoDtos.QsoRequest req, AuthUser user) {
        accessService.requireWrite(req.logbookId(), user);
        Logbook logbook = requireLogbook(req.logbookId());
        Station station = stationFor(logbook, req.stationId());
        validateDevice(req.deviceId(), user, null);
        Qso qso = new Qso();
        applyRequest(qso, req);
        qso.setLogbookId(logbook.getId());
        qso.setStationId(station.getId());
        if (qso.getPotaRef() == null && station.getPotaRef() != null) {
            qso.setPotaRef(station.getPotaRef());
        }
        qso.setOperatorUserId(user.id());
        qso.setStationCallsign(station.getCallsign());
        qso.setOperatorCallsign(station.getCallsign());
        qso.setMyGrid(station.getGrid());
        qso.setMyLat(station.getLatitude());
        qso.setMyLon(station.getLongitude());
        complete(qso);
        qsoMapper.insert(qso);
        adjustCount(logbook.getId(), 1);
        auditService.log("QSO_CREATE", "qso", qso.getId(), qso.getCallsign() + " " + qso.getBand() + " " + qso.getMode());
        return toViews(List.of(qso)).get(0);
    }

    @Transactional
    public QsoDtos.QsoView update(Long id, QsoDtos.QsoRequest req, AuthUser user) {
        Qso qso = getEntity(id, user);
        accessService.requireWrite(qso.getLogbookId(), user);
        // 编辑历史 QSO 时允许保留原设备；即使该设备已被折叠，也只是不可重新选择，不能导致保存失败。
        validateDevice(req.deviceId(), user, qso.getDeviceId());
        applyRequest(qso, req);
        // 换台站时，网格/坐标/操作呼号要跟着换；不传 stationId 则保持原台站
        if (req.stationId() != null && !req.stationId().equals(qso.getStationId())) {
            Logbook lb = requireLogbook(qso.getLogbookId());
            Station st = stationFor(lb, req.stationId());
            qso.setStationId(st.getId());
            qso.setStationCallsign(st.getCallsign());
            qso.setOperatorCallsign(st.getCallsign());
            qso.setMyGrid(st.getGrid());
            qso.setMyLat(st.getLatitude());
            qso.setMyLon(st.getLongitude());
        }
        complete(qso);
        qsoMapper.updateById(qso);
        auditService.log("QSO_UPDATE", "qso", id, qso.getCallsign());
        return toViews(List.of(qso)).get(0);
    }

    @Transactional
    public void delete(Long id, AuthUser user) {
        Qso qso = getEntity(id, user);
        accessService.requireWrite(qso.getLogbookId(), user);
        qsoMapper.deleteById(id);
        // QSO 是逻辑删除，外键 ON DELETE SET NULL 永远不会触发；
        // 若不显式清理，卡片会留在列表里指向一条已删记录，成为孤儿数据。
        // 卡片没有独立的 deleted 列，直接物理删除（卡片是 QSO 的从属记录）。
        int cards = qslCardMapper.delete(Wrappers.<QslCard>lambdaQuery().eq(QslCard::getQsoId, id));
        adjustCount(qso.getLogbookId(), -1);
        auditService.log("QSO_DELETE", "qso", id,
                qso.getCallsign() + (cards > 0 ? "（同时清理 " + cards + " 张关联 QSL 卡片）" : ""));
    }

    /** 设备必须是当前账号可用的、未折叠设备；管理员可操作任意设备。 */
    private void validateDevice(Long deviceId, AuthUser user, Long currentDeviceId) {
        if (deviceId == null) return;
        xyz.mlxkj.gbqlog.domain.entity.Device device = deviceMapper.selectById(deviceId);
        if (device == null) {
            throw new BizException(400, "设备不存在");
        }
        if (Boolean.TRUE.equals(device.getArchived())
                && (currentDeviceId == null || !currentDeviceId.equals(deviceId))) {
            throw new BizException(400, "设备已折叠，请先取消折叠");
        }
        if (!user.isAdmin() && !user.id().equals(device.getOwnerUserId())) {
            throw BizException.forbidden("无权使用该设备");
        }
    }

    /**
     * 取本次 QSO 使用的台站：必须在日志簿所属执照呼号名下。
     *
     * <p>日志簿按执照呼号一本，台站只是「在哪个地址、用哪个操作呼号」；
     * 不指定时取该呼号下最早建的台站，保证旧客户端不传 stationId 也能记。</p>
     */
    private Station stationFor(Logbook logbook, Long stationId) {
        String base = logbook.getCallsign() == null ? null
                : xyz.mlxkj.gbqlog.util.Texts.upper(xyz.mlxkj.gbqlog.util.Texts.baseCallsign(logbook.getCallsign()));
        if (stationId != null) {
            Station st = stationMapper.selectById(stationId);
            if (st == null) {
                throw BizException.notFound("台站");
            }
            if (Boolean.TRUE.equals(st.getArchived())) {
                throw new BizException(400, "台站 " + st.getCallsign() + " 已折叠，请先取消折叠或换一个台站");
            }
            if (base != null && !base.equalsIgnoreCase(LogbookService.baseCallsignOf(st))) {
                throw new BizException(400, "台站 " + st.getCallsign()
                        + " 不属于呼号 " + base + " 的日志簿");
            }
            return st;
        }
        // 老客户端/手工 API 没传 stationId 时：优先日志簿代表台站，再按呼号取最早未折叠台站。
        if (logbook.getStationId() != null) {
            Station preferred = stationMapper.selectById(logbook.getStationId());
            if (preferred != null && !Boolean.TRUE.equals(preferred.getArchived())
                    && (base == null || base.equalsIgnoreCase(LogbookService.baseCallsignOf(preferred)))) {
                return preferred;
            }
        }
        if (base == null) {
            throw new BizException(400, "日志簿缺少归属呼号，无法自动选择台站，请先修复日志簿或显式指定台站");
        }
        Station st = stationMapper.selectOne(Wrappers.<Station>lambdaQuery()
                .eq(Station::getBaseCallsign, base)
                .and(w -> w.isNull(Station::getArchived).or().eq(Station::getArchived, false))
                .orderByAsc(Station::getId).last("LIMIT 1"));
        if (st == null) {
            throw new BizException(400, "日志簿 " + base + " 下还没有可用台站，请先添加或取消折叠台站");
        }
        return st;
    }

    /** ADIF/迁移批量导入时复用，调用方负责事务与计数。 */
    public void insertBatchItem(Qso qso, Logbook logbook, Station station) {
        qso.setLogbookId(logbook.getId());
        qso.setStationId(station.getId());
        // 逐条 QSO 的 STATION_CALLSIGN / MY_GRIDSQUARE 优先（导入时可能保留 /5、/P 等操作呼号）；
        // 只有文件里没写、导入界面也没给默认值时才回落到台站。
        if (!hasText(qso.getStationCallsign())) {
            qso.setStationCallsign(station.getCallsign());
        }
        if (!hasText(qso.getMyGrid())) {
            qso.setMyGrid(station.getGrid());
        }
        if (qso.getMyLat() == null) {
            qso.setMyLat(station.getLatitude());
        }
        if (qso.getMyLon() == null) {
            qso.setMyLon(station.getLongitude());
        }
        if (qso.getOperatorCallsign() == null) {
            qso.setOperatorCallsign(station.getCallsign());
        }
        complete(qso);
        qsoMapper.insert(qso);
    }

    /**
     * ADIF 导入兜底：自动判定为空、而文件里带着 {@code APP_GBQLOG_SUBDIVISION} 时用它补写。
     *
     * <p>自动判定有值时<b>以判定为准</b>，文件里的值不覆盖（R8）——否则一份旧导出
     * 就能把规则修订后的正确结果顶掉。只动这两列，不碰 {@code updated_at}。</p>
     */
    public void applyImportedSubdivision(Qso qso, String zh) {
        if (qso == null || qso.getId() == null || !hasText(zh) || hasText(qso.getSubdivision())) {
            return;
        }
        // 港澳台（321/152/386）本身就是地区，R5 要求两列留空；
        // 否则我们自己导出的文件会把「澳门特别行政区」重新灌回去，违反 R5。
        if (qso.getDxcc() != null && (qso.getDxcc() == 321 || qso.getDxcc() == 152 || qso.getDxcc() == 386)) {
            return;
        }
        String value = zh.trim();
        qso.setSubdivision(value);
        // 中文省名能反查出英文；日本区名反查不到就留空（en 允许为空）
        qso.setSubdivisionEn(ChinaProvinces.enOf(value));
        qsoMapper.update(null, Wrappers.<Qso>lambdaUpdate()
                .eq(Qso::getId, qso.getId())
                .set(Qso::getSubdivision, qso.getSubdivision())
                .set(Qso::getSubdivisionEn, qso.getSubdivisionEn()));
    }

    public void adjustCount(Long logbookId, int delta) {
        if (delta > 0) {
            logbookMapper.update(null, Wrappers.<Logbook>lambdaUpdate()
                    .eq(Logbook::getId, logbookId)
                    .setSql("qso_count = qso_count + " + delta));
        } else {
            logbookMapper.update(null, Wrappers.<Logbook>lambdaUpdate()
                    .eq(Logbook::getId, logbookId)
                    .setSql("qso_count = CASE WHEN qso_count > 0 THEN qso_count - 1 ELSE 0 END"));
        }
    }

    public void recomputeCount(Long logbookId) {
        long count = qsoMapper.countByLogbook(logbookId);
        Logbook lb = new Logbook();
        lb.setId(logbookId);
        lb.setQsoCount((int) count);
        logbookMapper.updateById(lb);
    }

    private void applyRequest(Qso qso, QsoDtos.QsoRequest req) {
        qso.setCallsign(req.callsign().trim().toUpperCase(Locale.ROOT));
        qso.setMode(xyz.mlxkj.gbqlog.util.AdifStandard.mode(req.mode()));
        qso.setSubmode(xyz.mlxkj.gbqlog.util.AdifStandard.submode(req.submode()));
        qso.setQsoTimeUtc(req.qsoTimeUtc());
        qso.setBand(xyz.mlxkj.gbqlog.util.AdifStandard.band(req.band()));
        qso.setFreqMhz(req.freqMhz());
        qso.setFreqRxMhz(req.freqRxMhz());
        qso.setRstSent(req.rstSent());
        qso.setRstRecv(req.rstRecv());
        qso.setTxPower(req.txPower());
        qso.setRxPower(req.rxPower());
        qso.setGrid(upper(req.grid()));
        qso.setLat(req.lat());
        qso.setLon(req.lon());
        // 只填了网格没填坐标时按网格换算，地球视角才能立刻画出这条弧线
        if (qso.getGrid() != null && qso.getLat() == null && qso.getLon() == null) {
            double[] ll = GridUtil.toLatLon(qso.getGrid());
            if (ll != null) {
                qso.setLat(java.math.BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                qso.setLon(java.math.BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP));
            }
        }
        qso.setQth(req.qth());
        qso.setName(req.name());
        qso.setState(req.state());
        qso.setCnty(req.cnty());
        qso.setIota(upper(req.iota()));
        qso.setSotaRef(upper(req.sotaRef()));
        qso.setPotaRef(upper(req.potaRef()));
        qso.setWwffRef(upper(req.wwffRef()));
        qso.setQslSent(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.qslSent(), "N"));
        qso.setQslRcvd(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.qslRcvd(), "N"));
        qso.setQslSentVia(xyz.mlxkj.gbqlog.util.AdifStandard.via(req.qslSentVia()));
        qso.setQslRcvdVia(xyz.mlxkj.gbqlog.util.AdifStandard.via(req.qslRcvdVia()));
        qso.setLotwSent(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.lotwSent(), "N"));
        qso.setLotwRcvd(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.lotwRcvd(), "N"));
        qso.setEqslSent(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.eqslSent(), "N"));
        qso.setEqslRcvd(xyz.mlxkj.gbqlog.util.AdifStandard.qslStatus(req.eqslRcvd(), "N"));
        qso.setContestId(req.contestId());
        qso.setSrx(req.srx());
        qso.setStx(req.stx());
        qso.setSatName(xyz.mlxkj.gbqlog.util.AdifStandard.satName(req.satName()));
        qso.setPropMode(xyz.mlxkj.gbqlog.util.AdifStandard.propMode(req.propMode(), qso.getSatName()));
        // 填了卫星名就一定是卫星通联：PROP_MODE 统一 SAT
        qso.normalizeSatellitePropMode();
        qso.setSatMode(xyz.mlxkj.gbqlog.util.AdifStandard.submode(req.satMode()));
        qso.setRig(req.rig());
        qso.setAntenna(req.antenna());
        qso.setPeerAntenna(req.peerAntenna());
        if (hasText(req.confirmSource())) {
            qso.setConfirmSource(req.confirmSource().trim().toUpperCase(Locale.ROOT));
            // 手动把来源标成已确认时，补一个确认时间，否则导出会出现「有来源无时间」
            if (qso.getConfirmedAt() == null) {
                qso.setConfirmedAt(Times.now());
            }
        }
        qso.setDeviceId(req.deviceId());
        qso.setEmail(req.email());
        qso.setQslVia(req.qslVia());
        qso.setRemark(req.remark());
        qso.setNotes(req.notes());
    }

    private void complete(Qso qso) {
        if (qso.getQsoTimeUtc() == null) {
            qso.setQsoTimeUtc(Times.now());
        }
        if (qso.getBand() == null || qso.getBand().isBlank()) {
            qso.setBand(refDataService.bandOf(qso.getFreqMhz()));
        }
        if (qso.getRstSent() == null || qso.getRstSent().isBlank()) {
            qso.setRstSent(refDataService.defaultRst(qso.getMode()));
        }
        if (qso.getRstRecv() == null || qso.getRstRecv().isBlank()) {
            qso.setRstRecv(refDataService.defaultRst(qso.getMode()));
        }
        applyDxcc(qso);
        qso.setQslSent(nvl(qso.getQslSent(), "N"));
        qso.setQslRcvd(nvl(qso.getQslRcvd(), "N"));
        qso.setLotwSent(nvl(qso.getLotwSent(), "N"));
        qso.setLotwRcvd(nvl(qso.getLotwRcvd(), "N"));
        qso.setEqslSent(nvl(qso.getEqslSent(), "N"));
        qso.setEqslRcvd(nvl(qso.getEqslRcvd(), "N"));
    }

    /**
     * 用 DXCC 前缀库补全实体、CQ/ITU 分区、坐标，以及中国特有的实体编号与省份。
     *
     * <p>实体名先过一遍 {@link DxccService#canonicalEntity}：外部 ADIF 里若带着
     * {@code JiangXi China} 这种"省实体"（国内魔改 cty 文件的产物），一律落成
     * {@code China}，保证 DXCC 计数不虚高；省份另存 {@code qso.state}，
     * 由 {@link xyz.mlxkj.gbqlog.util.ChinaProvinces} 按工信部分区表判定。</p>
     */
    private void applyDxcc(Qso qso) {
        DxccService.DxccInfo info = dxccService.resolve(qso.getCallsign());
        if (hasText(qso.getCountry())) {
            qso.setCountry(DxccService.canonicalEntity(qso.getCountry()));
        } else {
            qso.setCountry(DxccService.canonicalEntity(info.entity()));
            qso.setCont(info.continent());
            if (qso.getLat() == null) {
                qso.setLat(info.latitude());
            }
            if (qso.getLon() == null) {
                qso.setLon(info.longitude());
            }
        }
        if (qso.getDxcc() == null && info.code() != null) {
            qso.setDxcc(info.code());
        }
        // 省份 / CQ / ITU 不再按呼号自动写入数据库：呼号只能推测省份，
        // 并不等于 LoTW 确认值。等 ADIF/LoTW 明确提供后再落库；
        // 展示层会给出带“推测”标记的临时值。
        // 地区（DXCC 下一级）：中国省级行政区 / 日本呼号区；港澳台与未覆盖实体为 null。
        // 与 state 是两件事：state 继续按 ADIF 语义双写（R2），这里只写新增的两列。
        // 按呼号重新解析实体，而不是用库里已有的 dxcc：
        // 编辑 QSO 时改了对方呼号，dxcc 字段不会跟着变（applyDxcc 只补空值），
        // 拿旧实体去解析地区会把 JA5ABC 当成中国呼号，地区就永远清不掉。
        SubdivisionService.Subdivision subdivision =
                subdivisionService.resolve(qso.getCallsign());
        qso.setSubdivision(subdivision == null ? null : subdivision.zh());
        qso.setSubdivisionEn(subdivision == null ? null : subdivision.en());
    }

    public List<QsoDtos.QsoView> toViews(List<Qso> list) {
        if (list.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, Logbook> logbooks = logbookMapper.selectBatchIds(
                        list.stream().map(Qso::getLogbookId).distinct().toList())
                .stream().collect(Collectors.toMap(Logbook::getId, Function.identity()));
        Map<Long, Station> stations = stationMapper.selectBatchIds(
                        list.stream().map(Qso::getStationId).distinct().toList())
                .stream().collect(Collectors.toMap(Station::getId, Function.identity()));
        Map<Long, xyz.mlxkj.gbqlog.domain.entity.Device> devices = list.stream()
                .map(Qso::getDeviceId).filter(java.util.Objects::nonNull).distinct().toList().isEmpty()
                ? Map.of()
                : deviceMapper.selectBatchIds(list.stream().map(Qso::getDeviceId)
                        .filter(java.util.Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(xyz.mlxkj.gbqlog.domain.entity.Device::getId, Function.identity()));
        Map<Long, AppUser> users = userMapper.selectBatchIds(
                        list.stream().map(Qso::getOperatorUserId).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        List<QsoDtos.QsoView> out = new ArrayList<>(list.size());
        for (Qso q : list) {
            Logbook lb = logbooks.get(q.getLogbookId());
            Station st = stations.get(q.getStationId());
            AppUser op = users.get(q.getOperatorUserId());
            // 展示用临时值：数据库没有 LoTW/ADIF 确认的分区时，按呼号/省份推算，
            // 并通过 zoneInferred 标记出来，前端会显示“推测”。
            Integer viewCqz = q.getCqz();
            Integer viewItuz = q.getItuz();
            boolean zoneInferred = viewCqz == null || viewItuz == null;
            String viewState = q.getState();
            String derivedProvince = ChinaProvinces.isChinaFamily(q.getCountry())
                    ? ChinaProvinces.of(q.getCallsign()) : null;
            boolean lotwConfirmed = "Y".equalsIgnoreCase(q.getLotwRcvd())
                    || "LOTW".equalsIgnoreCase(q.getConfirmSource());
            // 老数据里 state/cqz/ituz 可能是按呼号自动写入的；未获 LoTW 确认时，
            // 只要值与呼号推导一致，展示时仍标记为“推测”。
            boolean stateInferred = !hasText(viewState)
                    || (ChinaProvinces.isChinaFamily(q.getCountry()) && !lotwConfirmed
                        && derivedProvince != null && derivedProvince.equals(viewState));
            if (!hasText(viewState)) {
                viewState = derivedProvince;
            }
            if (zoneInferred && hasText(q.getCallsign())) {
                DxccService.DxccInfo zoneInfo = dxccService.resolve(q.getCallsign());
                if (viewCqz == null) {
                    viewCqz = zoneInfo.cqZone();
                }
                if (viewItuz == null) {
                    viewItuz = zoneInfo.ituZone();
                }
            }
            if (ChinaProvinces.isChinaFamily(q.getCountry()) && hasText(viewState)) {
                var zone = ChinaProvinces.chooseZone(viewState, viewItuz, viewCqz);
                if (zone != null) {
                    if (!lotwConfirmed && q.getCqz() != null && q.getItuz() != null
                            && zone.cq() == q.getCqz() && zone.itu() == q.getItuz()) {
                        zoneInferred = true;
                    }
                    viewCqz = zone.cq();
                    viewItuz = zone.itu();
                }
            }
            out.add(new QsoDtos.QsoView(
                    q.getId(), q.getLogbookId(), lb == null ? null : lb.getName(),
                    q.getStationId(), st == null ? null : st.getName(),
                    q.getOperatorUserId(), op == null ? null : op.getNickname(),
                    q.getStationCallsign(), q.getOperatorCallsign(), q.getCallsign(),
                    q.getBand(), q.getFreqMhz(), q.getMode(), q.getSubmode(), q.getQsoTimeUtc(),
                    q.getRstSent(), q.getRstRecv(), q.getTxPower(), q.getGrid(), q.getCountry(),
                    dxccNames.zh(q.getCountry()), dxccNames.en(q.getCountry()),
                    q.getCont(), q.getDxcc(), viewCqz, viewItuz,
                    stateInferred, zoneInferred,
                    viewState, q.getSubdivision(), q.getSubdivisionEn(), q.getPfx(),
                    Flags.ofEntity(q.getCountry()),
                    iso2Lower(Flags.iso2Of(q.getCountry())),
                    q.getQslSent(), q.getQslRcvd(), q.getQslSentVia(),
                    q.getQslRcvdVia(), q.getQslSentDate(), q.getQslRcvdDate(),
                    q.getLotwSent(), q.getLotwRcvd(), q.getLotwSentAt(), q.getEqslSent(),
                    q.getEqslRcvd(), q.getRemark(), q.getNotes(),
                    q.getPeerAntenna(), q.getAntenna(), q.getRig(),
                    q.getDeviceId(), q.getQth(), q.getName(), q.getEmail(), q.getQslVia(),
                    q.getIota(), q.getSotaRef(), q.getPotaRef(),
                    q.getPropMode(), xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(q.getSatName()), q.getSatMode(),
                    q.getConfirmedAt(), q.getConfirmSource(), q.getConfirmNote(), q.getCardNeed(),
                    q.getSignedAt(),
                    st == null ? null : st.getQth(),
                    st == null ? null : st.getGrid(),
                    st == null ? null : st.getCountry(),
                    st == null ? null : st.getState(),
                    q.getDeviceId() == null ? null : devices.get(q.getDeviceId()) == null ? null
                            : devices.get(q.getDeviceId()).getName(),
                    q.getDeviceId() == null ? null : devices.get(q.getDeviceId()) == null ? null
                            : devices.get(q.getDeviceId()).getDno(),
                    q.getDeviceId() == null ? null : devices.get(q.getDeviceId()) == null ? null
                            : devices.get(q.getDeviceId()).getAntenna(),
                    q.getDeviceId() == null ? null : devices.get(q.getDeviceId()) == null ? null
                            : devices.get(q.getDeviceId()).getPowerWatts(),
                    q.getFreqRxMhz(), q.getRxPower(), q.getLat(), q.getLon(),
                    q.getCnty(), q.getWwffRef(), q.getContestId(), q.getSrx(), q.getStx(),
                    q.getMyGrid(), q.getMyLat(), q.getMyLon(),
                    distanceOf(q),
                    tokenService.create(q.getId())));
        }
        return out;
    }

    /** 二字码转小写给 CSS 类用；查不到时返回 null，前端退化为地球占位符。 */
    private static String iso2Lower(String iso2) {
        return iso2 == null ? null : iso2.toLowerCase(Locale.ROOT);
    }

    private static Double distanceOf(Qso q) {
        Double d = xyz.mlxkj.gbqlog.util.GeoMath.distanceFromGrid(
                q.getMyGrid(),
                q.getMyLat() == null ? null : q.getMyLat().doubleValue(),
                q.getMyLon() == null ? null : q.getMyLon().doubleValue(),
                q.getGrid(),
                q.getLat() == null ? null : q.getLat().doubleValue(),
                q.getLon() == null ? null : q.getLon().doubleValue());
        return d == null ? null : xyz.mlxkj.gbqlog.util.GeoMath.round(d, 1);
    }

    private Logbook requireLogbook(Long id) {
        Logbook lb = logbookMapper.selectById(id);
        if (lb == null) {
            throw BizException.notFound("日志簿");
        }
        return lb;
    }

    private Station requireStation(Long id) {
        Station st = stationMapper.selectById(id);
        if (st == null) {
            throw BizException.notFound("台站");
        }
        return st;
    }

    private String primaryCallsign(Long userId, String fallback) {
        List<Callsign> list = callsignMapper.selectList(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getUserId, userId)
                .orderByDesc(Callsign::getVerified)
                .orderByAsc(Callsign::getId));
        return list.isEmpty() ? fallback : list.get(0).getCallsign();
    }

    /**
     * 数据库唯一键口径的精确判重：日志簿 + 呼号 + 波段 + 模式 + 秒级 UTC 时间。
     *
     * <p>这是所有导入路径都必须遵守的硬约束，与 MySQL 生成列 {@code dup_key}
     * 完全一致；{@code skipDuplicates} 不能绕过它。</p>
     */
    public boolean exactDuplicateExists(Long logbookId, String callsign, String band,
                                        String mode, LocalDateTime time) {
        if (logbookId == null || callsign == null || time == null) {
            return false;
        }
        return qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getCallsign, callsign.trim().toUpperCase(java.util.Locale.ROOT))
                .eq(Qso::getBand, band == null ? null : band.trim().toLowerCase(java.util.Locale.ROOT))
                .eq(Qso::getMode, mode == null ? null : mode.trim().toUpperCase(java.util.Locale.ROOT))
                .eq(Qso::getQsoTimeUtc, time.withNano(0))
                .eq(Qso::getDeleted, false)) > 0;
    }

    /**
     * 导入用的模糊判重：在精确键基础上容忍 ±60 秒误差。
     *
     * <p>唯一索引负责“同一秒绝对重复”；本方法只用于 ADIF/QLog/Wavelog 导入，
     * 容忍对方日志时间差几秒。{@code skipDuplicates=false} 只关闭这条软策略，
     * 不会绕过硬约束。</p>
     */
    public boolean duplicateExists(Long logbookId, String callsign, String band, String mode, LocalDateTime time) {
        if (logbookId == null || callsign == null || time == null) {
            return false;
        }
        return qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getCallsign, callsign.trim().toUpperCase(java.util.Locale.ROOT))
                .eq(Qso::getBand, band == null ? null : band.trim().toLowerCase(java.util.Locale.ROOT))
                .eq(Qso::getMode, mode == null ? null : mode.trim().toUpperCase(java.util.Locale.ROOT))
                .eq(Qso::getDeleted, false)
                .between(Qso::getQsoTimeUtc, time.minusSeconds(60), time.plusSeconds(60))) > 0;
    }

    /**
     * 只按呼号解析 DXCC 与下一级地区，供公开确认页 / 卡片签收页等没有完整 QSO 的场合展示。
     * 判不出实体时返回空串字段，调用方无需再判 null。
     */
    public Map<String, Object> dxccFields(String callsign) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        DxccService.DxccInfo info = hasText(callsign) ? dxccService.resolve(callsign) : null;
        String entity = info == null || !hasText(info.entity()) || "Unknown".equalsIgnoreCase(info.entity())
                ? "" : info.entity();
        SubdivisionService.Subdivision sub = entity.isEmpty() || info.code() == null
                ? null : subdivisionService.resolve(callsign, info.code());
        m.put("country", entity);
        m.put("countryZh", entity.isEmpty() ? "" : nvl(dxccNames.zh(entity), ""));
        m.put("countryEn", entity.isEmpty() ? "" : nvl(dxccNames.en(entity), ""));
        m.put("flag", entity.isEmpty() ? "" : Flags.ofEntity(entity));
        m.put("flagIso2", entity.isEmpty() ? "" : iso2Lower(Flags.iso2Of(entity)));
        m.put("subdivision", sub == null ? "" : nvl(sub.zh(), ""));
        m.put("subdivisionEn", sub == null ? "" : nvl(sub.en(), ""));
        return m;
    }

    /**
     * 快速 QSO 预校验：解析呼号 DXCC / 下一级地区，并统计当前日志簿里的 DUPE 与历史通联。
     * 权限与普通日志查询一致；操作员只统计自己录入的记录，避免泄露其他操作员的数据。
     */
    public QsoDtos.PrecheckResponse precheck(Long logbookId, String callsign, String band,
                                             String mode, AuthUser user) {
        accessService.requireRead(logbookId, user);
        String call = callsign == null ? "" : callsign.trim().toUpperCase(Locale.ROOT);
        Map<String, Object> dx = dxccFields(call);
        if (call.isBlank()) {
            return new QsoDtos.PrecheckResponse("", "", "", "", "", "", "", "", "", false, 0, null);
        }
        Long operatorId = accessService.OPERATOR.equals(accessService.role(logbookId, user))
                ? user.id() : null;
        LambdaQueryWrapper<Qso> base = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getDeleted, false)
                .eq(Qso::getCallsign, call);
        if (operatorId != null) {
            base.eq(Qso::getOperatorUserId, operatorId);
        }
        long worked = qsoMapper.selectCount(base);

        boolean dupe = false;
        if (hasText(band) && hasText(mode)) {
            LambdaQueryWrapper<Qso> dupeQuery = Wrappers.<Qso>lambdaQuery()
                    .eq(Qso::getLogbookId, logbookId)
                    .eq(Qso::getDeleted, false)
                    .eq(Qso::getCallsign, call)
                    .eq(Qso::getBand, band.trim())
                    .eq(Qso::getMode, mode.trim().toUpperCase(Locale.ROOT));
            if (operatorId != null) {
                dupeQuery.eq(Qso::getOperatorUserId, operatorId);
            }
            dupe = qsoMapper.selectCount(dupeQuery) > 0;
        }

        LambdaQueryWrapper<Qso> lastQuery = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .eq(Qso::getDeleted, false)
                .eq(Qso::getCallsign, call);
        if (operatorId != null) {
            lastQuery.eq(Qso::getOperatorUserId, operatorId);
        }
        lastQuery.orderByDesc(Qso::getQsoTimeUtc).orderByDesc(Qso::getId).last("LIMIT 1");
        Qso last = qsoMapper.selectOne(lastQuery);
        Map<String, Object> lastView = null;
        if (last != null) {
            lastView = new java.util.LinkedHashMap<>();
            lastView.put("id", last.getId());
            lastView.put("band", last.getBand());
            lastView.put("mode", last.getMode());
            lastView.put("freqMhz", last.getFreqMhz());
            lastView.put("qsoTimeUtc", last.getQsoTimeUtc());
            lastView.put("rstSent", last.getRstSent());
            lastView.put("rstRecv", last.getRstRecv());
            lastView.put("stationCallsign", last.getStationCallsign());
        }
        String subdivision = str(dx.get("subdivision"));
        return new QsoDtos.PrecheckResponse(
                call,
                str(dx.get("country")),
                str(dx.get("countryZh")),
                str(dx.get("countryEn")),
                str(dx.get("flag")),
                str(dx.get("flagIso2")),
                subdivision,
                str(dx.get("subdivisionEn")),
                subdivision,
                dupe,
                worked,
                lastView
        );
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /**
     * 公开页数据。刻意把「通联确认」与「卡片签收」两组状态分开返回：
     * 前者表示这次通联是否被对方认可，后者表示实寄卡片是否被签收，二者互不替代。
     */
    /** 校验公开确认/签收链接令牌与对应 QSO 是否存在（不返回任何业务数据）。 */
    public void validatePublicToken(String token) {
        requirePublicQso(tokenService.parse(token));
    }

    public Map<String, Object> publicView(String token) {
        Long id = tokenService.parse(token);
        Qso q = requirePublicQso(id);
        Map<String, Object> m = new HashMap<>();
        m.put("callsign", q.getCallsign());
        m.put("stationCallsign", q.getStationCallsign());
        m.put("operatorCallsign", q.getOperatorCallsign());
        m.put("band", q.getBand());
        m.put("mode", q.getMode());
        m.put("submode", q.getSubmode());
        m.put("qsoTimeUtc", q.getQsoTimeUtc());
        m.put("freqMhz", q.getFreqMhz());
        m.put("country", q.getCountry());
        m.put("countryZh", dxccNames.zh(q.getCountry()));
        m.put("countryEn", dxccNames.en(q.getCountry()));
        m.put("flag", Flags.ofEntity(q.getCountry()));
        m.put("flagIso2", iso2Lower(Flags.iso2Of(q.getCountry())));
        m.put("subdivision", nvl(q.getSubdivision(), ""));
        m.put("subdivisionEn", nvl(q.getSubdivisionEn(), ""));
        m.put("state", nvl(q.getState(), ""));
        m.put("grid", q.getGrid());
        m.put("myGrid", q.getMyGrid());
        // 我方视角：rstSent 为我方发给对方，rstRecv 为我方收到对方
        m.put("rstSent", q.getRstSent());
        m.put("rstRecv", q.getRstRecv());

        // —— 通联确认 ——
        // 全局 Jackson 配置为 non_null，这里字符串字段一律兜底成空串，
        // 保证公开页拿到的字段集合恒定，前端不必到处判 undefined。
        m.put("confirmed", q.getConfirmedAt() != null);
        m.put("confirmedAt", q.getConfirmedAt());
        m.put("confirmSource", nvl(q.getConfirmSource(), ""));
        m.put("confirmNote", nvl(q.getConfirmNote(), ""));
        m.put("cardNeed", nvl(q.getCardNeed(), ""));

        // —— 卡片签收 ——
        m.put("signed", q.getSignedAt() != null);
        m.put("signedAt", q.getSignedAt());
        m.put("qslSent", nvl(q.getQslSent(), ""));
        m.put("qslSentVia", nvl(resolvedSentVia(q), ""));
        m.put("qslSentDate", q.getQslSentDate());
        m.put("qslRcvd", nvl(q.getQslRcvd(), ""));
        m.put("qslRcvdDate", q.getQslRcvdDate());
        m.put("qslRcvdVia", nvl(q.getQslRcvdVia(), ""));

        // 本机已记录的对方天馈 / 备注
        m.put("peerAntenna", nvl(q.getPeerAntenna(), ""));
        m.put("remark", nvl(q.getRemark(), ""));
        return m;
    }

    /**
     * 签收页/收卡页展示的「发卡方式」：优先 QSO 的 QSL_SENT_VIA，
     * 老数据可能只把方式记在关联的寄出卡上，此时回落到 OUT 卡。
     */
    private String resolvedSentVia(Qso q) {
        String via = normalizeVia(q.getQslSentVia());
        if (via != null) {
            return via;
        }
        List<QslCard> cards = qslCardMapper.selectList(Wrappers.<QslCard>lambdaQuery()
                .eq(QslCard::getQsoId, q.getId())
                .eq(QslCard::getDirection, "OUT")
                .isNotNull(QslCard::getQslVia)
                .orderByDesc(QslCard::getId));
        for (QslCard c : cards) {
            String cardVia = normalizeVia(c.getQslVia());
            if (cardVia != null) {
                return cardVia;
            }
        }
        return null;
    }

    /**
     * 对方确认通联（不涉及卡片签收）。
     * cardNeed 沿用老版本语义：0 无需卡片 / 1 需要卡片 / 2 先前已交换过。
     */
    @Transactional
    public void confirmPublic(String token, QsoDtos.PublicConfirmRequest req) {
        Long id = tokenService.parse(token);
        Qso q = requirePublicQso(id);
        String call = req.callsign() == null ? "" : req.callsign().trim();
        if (!q.getCallsign().equalsIgnoreCase(call)) {
            throw new BizException(400, "呼号与记录不匹配");
        }
        if (q.getConfirmedAt() != null) {
            throw new BizException(400, "该通联已确认，无需重复操作");
        }

        q.setConfirmedAt(Times.now());
        q.setConfirmSource("PUBLIC_LINK");
        if (hasText(req.note())) {
            q.setConfirmNote(trimTo(req.note(), 500));
        }
        // 对方天馈 -> ADIF 标准字段 ANTENNA（导出时使用）
        if (hasText(req.antenna())) {
            q.setPeerAntenna(trimTo(req.antenna(), 64));
        }
        // 对方报的 RST 与本机记录方向相反
        if (hasText(req.rstSent())) {
            q.setRstRecv(trimTo(req.rstSent(), 16));
        }
        if (hasText(req.rstRecv())) {
            q.setRstSent(trimTo(req.rstRecv(), 16));
        }
        if (hasText(req.cardNeed())) {
            q.setCardNeed(normalizeCardNeed(req.cardNeed()));
        }
        qsoMapper.updateById(q);
        auditService.log("QSO_PUBLIC_CONFIRM", "qso", q.getId(),
                "对方 " + q.getCallsign() + " 通过公开链接确认通联");
    }

    /**
     * 对方签收卡片（不涉及通联确认）。
     *
     * <p><b>签收的含义只有一个</b>：对方收到了<b>我寄出去的那张卡</b>（{@code direction=OUT}）。
     * 所以这里只写两处：{@code qso.signed_at}（我寄的卡被对方签收的时刻）和寄出卡的状态
     * {@code SENT → SIGNED}。<b>绝不</b>写 {@code qso.qsl_rcvd*}（那表示"我收到了对方的卡"，
     * 是另一件事、由我本人记录），也<b>绝不</b>动来卡（{@code direction=IN}）——来卡本人收到即
     * {@code RECEIVED}，{@code SIGNED} 对来卡是非法态（见 {@code QslService#assertTransition}）。</p>
     */
    @Transactional
    public void signPublic(String token, QsoDtos.PublicSignRequest req) {
        Long id = tokenService.parse(token);
        Qso q = requirePublicQso(id);
        if (hasText(req.callsign()) && !q.getCallsign().equalsIgnoreCase(req.callsign().trim())) {
            throw new BizException(400, "呼号与记录不匹配");
        }

        LocalDateTime now = Times.now();
        // 只有我方已登记发卡方式时，才把它沿用到收卡渠道；
        // 否则保持旧语义：签收不碰 qsl_rcvd_via（那是"我收到对方的卡"）。
        String sentVia = normalizeVia(q.getQslSentVia());
        String via = hasText(sentVia) ? sentVia : normalizeVia(req.qslVia());
        boolean changed = false;
        if (q.getSignedAt() == null) {
            q.setSignedAt(now);
            changed = true;
        }
        if (hasText(sentVia) && !sentVia.equals(q.getQslRcvdVia())) {
            q.setQslRcvdVia(sentVia);
            changed = true;
        }
        if (changed) {
            qsoMapper.updateById(q);
        }

        // 卡片层面：只同步寄出卡（OUT）
        List<xyz.mlxkj.gbqlog.domain.entity.QslCard> cards = qslCardMapper.selectList(
                Wrappers.<xyz.mlxkj.gbqlog.domain.entity.QslCard>lambdaQuery()
                        .eq(xyz.mlxkj.gbqlog.domain.entity.QslCard::getQsoId, q.getId())
                        .eq(xyz.mlxkj.gbqlog.domain.entity.QslCard::getDirection, "OUT"));
        for (xyz.mlxkj.gbqlog.domain.entity.QslCard c : cards) {
            if ("SIGNED".equals(c.getStatus())) {
                continue;
            }
            // 公开签收本身就是"对方已收到"的权威证据：即使此前没登记成 SENT，
            // 也直接落 SIGNED，并补一个寄出时间，避免出现"已签收但没寄出时间"的空档
            c.setStatus("SIGNED");
            if (c.getSentAt() == null) {
                c.setSentAt(now);
            }
            if (c.getSignedAt() == null) {
                c.setSignedAt(now);
            }
            if (hasText(req.qslVia())) {
                c.setQslVia(normalizeVia(req.qslVia()));
            } else if (hasText(q.getQslSentVia())) {
                c.setQslVia(normalizeVia(q.getQslSentVia()));
            }
            if (hasText(req.note())) {
                c.setNote(trimTo(req.note(), 255));
            }
            qslCardMapper.updateById(c);
        }
        auditService.log("QSO_PUBLIC_SIGN", "qso", q.getId(),
                "对方 " + q.getCallsign() + " 签收我方寄出的卡片");
    }

    /** ADIF QSL_RCVD_VIA 取值：B=bureau D=direct E=electronic M=manager */
    private static String normalizeVia(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        return switch (s) {
            case "B", "BUREAU", "卡片局" -> "B";
            case "D", "DIRECT", "直邮" -> "D";
            case "E", "ELECTRONIC", "电子" -> "E";
            case "M", "MANAGER", "管理员" -> "M";
            default -> s.length() > 8 ? s.substring(0, 8) : s;
        };
    }

    /**
     * 卡片需求归一化。老版本用 0/1/2，但公开页访客更习惯填 Y/N，
     * 因此这里同时接受 ADIF 风格与中文描述：
     * 1 / Y / YES / 需要 → 1（需要卡片）
     * 0 / N / NO / 不需要 → 0（无需卡片）
     * 2 / 已交换 → 2（先前已交换过）
     */
    private static String normalizeCardNeed(String v) {
        String s = v.trim().toUpperCase(Locale.ROOT);
        return switch (s) {
            case "0", "N", "NO", "不需要", "无需", "无需卡片" -> "0";
            case "1", "Y", "YES", "需要", "需要卡片" -> "1";
            case "2", "已交换", "先前已交换", "已交换过" -> "2";
            default -> throw new BizException(400, "卡片需求只能是 0/1/2（或 Y/N）");
        };
    }

    private Qso requirePublicQso(Long id) {
        Qso q = qsoMapper.selectById(id);
        if (q == null || Boolean.TRUE.equals(q.getDeleted())) {
            throw BizException.notFound("通联记录");
        }
        return q;
    }
}
