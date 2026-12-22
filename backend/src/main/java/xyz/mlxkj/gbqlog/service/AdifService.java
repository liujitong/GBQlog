package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.springframework.dao.DuplicateKeyException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;

import static xyz.mlxkj.gbqlog.util.Texts.upper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.AdifStandard;
import xyz.mlxkj.gbqlog.util.DxccEntityCodes;
import xyz.mlxkj.gbqlog.util.DxccNames;
import xyz.mlxkj.gbqlog.util.GridUtil;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ADIF 3.1.8 导入导出。解析按字节长度处理，兼容中文备注等 UTF-8 内容。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdifService {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");
    /** 自定义扩展字段用的完整时间戳（ADIF 风格 yyyyMMddHHmmss，UTC） */
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final QsoMapper qsoMapper;
    private final StationMapper stationMapper;
    private final DeviceMapper deviceMapper;
    private final LogbookService logbookService;
    private final AccessService accessService;
    private final QsoService qsoService;
    private final RefDataService refDataService;
    private final ObjectMapper objectMapper;
    private final xyz.mlxkj.gbqlog.config.AppProperties props;
    private final AuditService auditService;
    private final DxccNames dxccNames;
    private final DxccService dxccService;

    /**
     * 测试专用故障注入：{@code gbqlog.import.fail-after=N}（N&gt;0）时第 N 条成功后抛异常，
     * 用来证明「导入是原子的」。生产默认 0 = 关闭，不写入配置文件也能正常工作。
     */
    @org.springframework.beans.factory.annotation.Value("${gbqlog.import.fail-after:0}")
    private int failAfter;

    @Transactional(rollbackFor = Exception.class)
    public QsoDtos.ImportResult importAdif(String content, Long logbookId, boolean skipDuplicates, AuthUser user) {
        return importAdif(content, logbookId, skipDuplicates, user, null);
    }

    /**
     * 按指定台站导入。
     *
     * <p><b>单事务</b>：整批导入（含建簿/补成员/回写计数）要么全成，要么一条不落 ——
     * 此前 5 参重载没有事务，异常时前 N 条已提交、{@code qso_count} 也永久漂移。
     * 注意循环里对**单条记录**的失败仍是「跳过并计数」，那是业务容错，不是回滚。</p>
     *
     * @param stationId 不为 null 时，用它覆盖日志簿上的默认台站——导入历史文件时，
     *                  这些记录往往是在别的地点操作的
     */
    @Transactional(rollbackFor = Exception.class)
    public QsoDtos.ImportResult importAdif(String content, Long logbookId, boolean skipDuplicates,
                                        AuthUser user, QsoDtos.ImportOptions defaults) {
        Logbook logbook = logbookService.require(logbookId);
        // 导入前自愈：交付脚本/整库 SQL 直插造成的「孤儿簿」（成员表为空、callsign 为空）
        // 在这里补齐，否则普通用户导完自己也看不见数据
        logbook = logbookService.healForImport(logbook);
        accessService.requireWrite(logbookId, user);
        // 日志簿按执照呼号一本，台站必须属于这个呼号；没指定就用该呼号下最早的台站
        String license = logbook.getCallsign();
        Station station;
        if (defaults != null && defaults.stationId() != null) {
            station = stationMapper.selectById(defaults.stationId());
            if (station == null) {
                throw BizException.notFound("台站");
            }
            String base = LogbookService.baseCallsignOf(station);
            if (license != null && !license.equalsIgnoreCase(base)) {
                throw new BizException(400, "台站 " + station.getCallsign()
                        + " 不属于呼号 " + license + " 的日志簿，请换一个台站或换日志簿");
            }
        } else {
            station = stationMapper.selectOne(Wrappers.<Station>lambdaQuery()
                    .eq(Station::getBaseCallsign, license)
                    .orderByAsc(Station::getId).last("LIMIT 1"));
            if (station == null) {
                station = stationMapper.selectById(logbook.getStationId());
            }
        }
        if (station == null) {
            throw new BizException(400, "日志簿 " + license + " 下还没有台站，请先在「台站与资源」里添加");
        }
        List<Map<String, String>> records = parse(content);
        int imported = 0;
        int duplicated = 0;
        int failed = 0;
        List<String> messages = new ArrayList<>();
        List<Qso> inserted = new ArrayList<>();

        for (int idx = 0; idx < records.size(); idx++) {
            Map<String, String> r = records.get(idx);
            try {
                String call = upper(r.get("CALL"));
                if (call == null) {
                    failed++;
                    continue;
                }
                LocalDateTime time = parseTime(r);
                if (time == null) {
                    failed++;
                    if (messages.size() < 20) {
                        messages.add("第 " + (idx + 1) + " 条缺少 QSO_DATE/TIME_ON，已跳过");
                    }
                    continue;
                }
                String mode = upper(r.get("MODE"));
                if (mode == null) {
                    mode = "SSB";
                }
                BigDecimal freq = decimal(r.get("FREQ"));
                // ADIF 的 BAND 枚举是小写结尾（20m / 70cm），不能用 upper()
                String band = adifBand(r.get("BAND"));
                if (band == null && freq != null) {
                    band = refDataService.bandOf(freq);
                }
                // 硬约束：同一秒同键重复无论如何都不新增；skipDuplicates 只控制 ±60 秒模糊判重
                if (qsoService.exactDuplicateExists(logbookId, call, band, mode, time)) {
                    duplicated++;
                    continue;
                }
                if (skipDuplicates && qsoService.duplicateExists(logbookId, call, band, mode, time)) {
                    duplicated++;
                    continue;
                }
                Qso q = new Qso();
                q.setCallsign(call);
                q.setQsoTimeUtc(time);
                q.setMode(mode);
                q.setSubmode(upper(r.get("SUBMODE")));
                q.setBand(band);
                q.setFreqMhz(freq);
                q.setFreqRxMhz(decimal(r.get("FREQ_RX")));
                q.setRstSent(r.get("RST_SENT"));
                q.setRstRecv(r.get("RST_RCVD"));
                q.setTxPower(decimal(r.get("TX_PWR")));
                q.setRxPower(decimal(r.get("RX_PWR")));
                q.setGrid(upper(r.get("GRIDSQUARE")));
                // 对方网格比 DXCC 实体质心精确得多：有网格就直接换算坐标，地球视角才能逐条画弧线
                if (q.getGrid() != null && q.getLat() == null) {
                    double[] ll = GridUtil.toLatLon(q.getGrid());
                    if (ll != null) {
                        q.setLat(BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                        q.setLon(BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP));
                    }
                }
                double[] ll = adifLatLon(r);
                if (ll != null) {
                    q.setLat(BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                    q.setLon(BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP));
                }
                q.setDxcc(integer(r.get("DXCC")));
                q.setCountry(r.get("COUNTRY"));
                q.setCont(upper(r.get("CONT")));
                q.setCqz(integer(r.get("CQZ")));
                q.setItuz(integer(r.get("ITUZ")));
                q.setPfx(upper(r.get("PFX")));
                q.setState(upper(r.get("STATE")));
                q.setCnty(upper(r.get("CNTY")));
                q.setIota(upper(r.get("IOTA")));
                q.setSotaRef(upper(r.get("SOTA_REF")));
                q.setPotaRef(upper(r.get("POTA_REF")));
                q.setWwffRef(upper(r.get("WWFF_REF")));
                q.setQslSent(one(r.get("QSL_SENT"), "N"));
                q.setQslRcvd(one(r.get("QSL_RCVD"), "N"));
                q.setQslSentVia(upper(r.get("QSL_SENT_VIA")));
                q.setQslRcvdVia(upper(r.get("QSL_RCVD_VIA")));
                q.setQslSentDate(date(r.get("QSLSDATE")));
                q.setQslRcvdDate(date(r.get("QSLRDATE")));
                q.setLotwSent(one(r.get("LOTW_QSL_SENT"), "N"));
                q.setLotwRcvd(one(r.get("LOTW_QSL_RCVD"), "N"));
                // 已拿到 LoTW 确认的记录必然上传过；导入时直接标为已上传，避免再次上传
                if ("Y".equalsIgnoreCase(q.getLotwRcvd())) {
                    q.setLotwSent("Y");
                }
                q.setEqslSent(one(r.get("EQSL_QSL_SENT"), "N"));
                q.setEqslRcvd(one(r.get("EQSL_QSL_RCVD"), "N"));
                q.setContestId(r.get("CONTEST_ID"));
                q.setSrx(r.get("SRX"));
                q.setStx(r.get("STX"));
                q.setPropMode(upper(r.get("PROP_MODE")));
                q.setSatName(xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(upper(r.get("SAT_NAME"))));
                // 填了卫星名就一定是卫星通联：PROP_MODE 统一 SAT
                q.normalizeSatellitePropMode();
                q.setSatMode(upper(r.get("SAT_MODE")));
                q.setRig(first(r.get("MY_RIG"), r.get("RIG")));
                // ADIF：MY_ANTENNA = 本台天线，ANTENNA = 对方天线，两者不可混用
                q.setAntenna(first(r.get("MY_ANTENNA"), r.get("ANTENNA")));
                q.setPeerAntenna(r.get("ANTENNA"));
                q.setName(r.get("NAME"));
                q.setQth(r.get("QTH"));
                q.setEmail(r.get("EMAIL"));
                q.setQslVia(r.get("QSL_VIA"));
                q.setRemark(first(first(r.get("COMMENT"), r.get("REMARK")), r.get("QSLMSG")));
                q.setNotes(r.get("NOTES"));
                // 自定义扩展：确认/签收信息（ADIF 无标准字段）
                q.setConfirmSource(upper(r.get("APP_GBQLOG_CONFIRM_SOURCE")));
                q.setConfirmNote(r.get("APP_GBQLOG_CONFIRM_NOTE"));
                q.setConfirmedAt(time(r.get("APP_GBQLOG_CONFIRM_AT")));
                q.setSignedAt(time(r.get("APP_GBQLOG_SIGNED_AT")));
                // 导入时用 ADIF 的 QSL/LoTW 状态补确认：
                // LoTW 已确认必然上传过；纸质 QSL 已收也算确认，避免导入后显示“未确认”。
                if (q.getConfirmedAt() == null) {
                    if ("Y".equalsIgnoreCase(q.getLotwRcvd())) {
                        LocalDate d = firstDate(r.get("LOTW_QSLRDATE"), r.get("QSLRDATE"));
                        q.setConfirmedAt(d == null ? q.getQsoTimeUtc() : d.atStartOfDay());
                        if (!hasText(q.getConfirmSource())) {
                            q.setConfirmSource("LOTW");
                        }
                    } else if ("Y".equalsIgnoreCase(q.getQslRcvd())) {
                        LocalDate d = date(r.get("QSLRDATE"));
                        q.setConfirmedAt(d == null ? q.getQsoTimeUtc() : d.atStartOfDay());
                        if (!hasText(q.getConfirmSource())) {
                            q.setConfirmSource("IMPORT");
                        }
                    }
                }
                // 地区以自动判定为准；只有判定为空时才用文件里的值兜底（见 insertBatchItem 之后）
                String fileSubdivision = r.get("APP_GBQLOG_SUBDIVISION");
                // 本台呼号与网格是「这条 QSO 当时实际怎么发的」，必须原样保留：
                // N0CALL/5、/P 这类操作呼号若被台站默认值顶掉，LoTW 会按错证书签名、
                // 导出的 ADIF 也不再是原始记录。缺失时才用导入界面选的默认值补。
                q.setStationCallsign(upper(r.get("STATION_CALLSIGN")));
                q.setMyGrid(upper(r.get("MY_GRIDSQUARE")));
                q.setOperatorCallsign(upper(first(r.get("OPERATOR"), r.get("STATION_CALLSIGN"))));
                // 导入时统一套用操作者选的默认值：历史文件里的 MY_* 常常是空的
                applyDefaults(q, defaults);
                // 导入值也要先按 ADIF 枚举归一化，避免把 20M / usb / YES 原样落库
                q.setBand(AdifStandard.band(q.getBand()));
                q.setMode(AdifStandard.mode(q.getMode()));
                q.setSubmode(AdifStandard.submode(q.getSubmode()));
                q.setQslSent(AdifStandard.qslStatus(q.getQslSent(), "N"));
                q.setQslRcvd(AdifStandard.qslStatus(q.getQslRcvd(), "N"));
                q.setQslSentVia(AdifStandard.via(q.getQslSentVia()));
                q.setQslRcvdVia(AdifStandard.via(q.getQslRcvdVia()));
                q.setLotwSent(AdifStandard.qslStatus(q.getLotwSent(), "N"));
                q.setLotwRcvd(AdifStandard.qslStatus(q.getLotwRcvd(), "N"));
                q.setEqslSent(AdifStandard.qslStatus(q.getEqslSent(), "N"));
                q.setEqslRcvd(AdifStandard.qslStatus(q.getEqslRcvd(), "N"));
                q.setSatName(AdifStandard.satName(q.getSatName()));
                q.setPropMode(AdifStandard.propMode(q.getPropMode(), q.getSatName()));
                q.setSatMode(AdifStandard.submode(q.getSatMode()));
                q.setOperatorUserId(user.id());
                q.setExtra(toExtra(r));
                try {
                    qsoService.insertBatchItem(q, logbook, station);
                } catch (DuplicateKeyException dup) {
                    // 并发导入或唯一索引兜底：按“重复”计数，不写成失败
                    duplicated++;
                    continue;
                }
                qsoService.applyImportedSubdivision(q, fileSubdivision);
                inserted.add(q);
                imported++;
            } catch (Exception e) {
                failed++;
                if (messages.size() < 20) {
                    messages.add("第 " + (idx + 1) + " 条导入失败：" + e.getMessage());
                }
            }
            // 故障注入必须在 try 之外抛，才能冲出本方法触发整个导入事务回滚
            if (failAfter > 0 && imported >= failAfter) {
                throw new BizException(500, "导入已中断（测试注入 gbqlog.import.fail-after="
                        + failAfter + "）：本次导入全部回滚");
            }
        }
        if (imported > 0) {
            // 用实际行数重算而不是「加 imported 条」：重复/历史漂移都能一次纠回来
            logbookService.resyncQsoCount(logbook.getId());
        }
        List<QsoDtos.QsoView> preview = inserted.isEmpty() ? List.of()
                : qsoService.toViews(inserted.subList(0, Math.min(10, inserted.size())));
        // 网格一致性只提示，不阻断导入：my_grid 与所选台站 grid 前缀不一致时提醒核对。
        int gridWarnings = 0;
        for (Qso q : inserted) {
            if (q.getStationId() == null || q.getMyGrid() == null || q.getMyGrid().isBlank()) continue;
            Station st = stationMapper.selectById(q.getStationId());
            if (st != null && !gridCompatible(q.getMyGrid(), st.getGrid())) gridWarnings++;
        }
        if (gridWarnings > 0) {
            messages.add("网格一致性提示：" + gridWarnings + " 条 QSO 的 MY_GRID 与所选台站网格不一致，请到「LoTW → 台站一致性检查」核对");
        }
        messages.add(0, "解析 " + records.size() + " 条，成功 " + imported + " 条，重复 " + duplicated + " 条，失败 " + failed + " 条");
        // 导入属于批量写操作：留一条审计，事后能对上「谁在什么时候导了多少条」
        auditService.log("QSO_IMPORT", "logbook", logbookId,
                "文件/文本导入：解析 " + records.size() + " 条，成功 " + imported + " 条，重复 " + duplicated + " 条，失败 " + failed + " 条");
        return new QsoDtos.ImportResult(imported, duplicated, failed, records.size(), messages, preview);
    }

    /** 把导入界面选的台站/设备/呼号等默认值写进 QSO；原文件里有值的不覆盖。 */
    private void applyDefaults(Qso q, QsoDtos.ImportOptions d) {
        if (d == null) {
            return;
        }
        Station st = null;
        if (d.stationId() != null) {
            st = stationMapper.selectById(d.stationId());
            if (st != null) {
                q.setStationId(st.getId());
                // forceStation：以「调用方选的台站」为准（Wavelog 兼容接口按 station_profile_id 上传时）
                boolean force = d.forceStation();
                if (force || q.getMyGrid() == null || q.getMyGrid().isBlank()) {
                    if (hasText(st.getGrid())) {
                        q.setMyGrid(st.getGrid().trim().toUpperCase(Locale.ROOT));
                    }
                }
                if (force || q.getMyLat() == null) {
                    q.setMyLat(st.getLatitude());
                }
                if (force || q.getMyLon() == null) {
                    q.setMyLon(st.getLongitude());
                }
                if (force) {
                    String call = hasText(d.stationCallsign()) ? d.stationCallsign() : st.getCallsign();
                    if (hasText(call)) {
                        q.setStationCallsign(call.trim().toUpperCase(Locale.ROOT));
                    }
                } else if (d.stationCallsign() == null || d.stationCallsign().isBlank()) {
                    if (q.getStationCallsign() == null || q.getStationCallsign().isBlank()) {
                        q.setStationCallsign(st.getCallsign());
                    }
                }
            }
        }
        // 设备/天线/功率：显式传入的默认值优先，其次用台站自己的默认配置。
        // Wavelog 兼容接口按 station_profile_id 上传时不会另传默认设备，
        // 这里把台站默认设备带进 QSO；文件里已经写明的值不覆盖。
        Long deviceId = d.deviceId() != null ? d.deviceId()
                : (st == null ? null : st.getDefaultDeviceId());
        if (deviceId != null && q.getDeviceId() == null) {
            q.setDeviceId(deviceId);
        }
        // 显式传入的默认呼号同样只补空：文件里写明的操作呼号更可信
        if (hasText(d.stationCallsign()) && !hasText(q.getStationCallsign())) {
            q.setStationCallsign(d.stationCallsign().trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(d.operatorCallsign()) && !hasText(q.getOperatorCallsign())) {
            q.setOperatorCallsign(d.operatorCallsign().trim().toUpperCase(Locale.ROOT));
        }
        // 台站只指定默认设备；功率/天线等电台默认值全部从设备取。
        xyz.mlxkj.gbqlog.domain.entity.Device dev = null;
        if (st != null && st.getDefaultDeviceId() != null) {
            dev = deviceMapper.selectById(st.getDefaultDeviceId());
        }
        String antenna = hasText(d.antenna()) ? d.antenna()
                : (dev == null ? null : dev.getAntenna());
        if (hasText(antenna) && q.getAntenna() == null) {
            q.setAntenna(antenna.trim());
        }
        java.math.BigDecimal txPower = d.txPower() != null ? d.txPower()
                : (dev == null ? null : dev.getPowerWatts());
        if (txPower != null && q.getTxPower() == null) {
            q.setTxPower(txPower);
        }
    }

    private static boolean gridCompatible(String a, String b) {
        if (a == null || a.isBlank() || b == null || b.isBlank()) return false;
        String x = a.trim().toUpperCase(java.util.Locale.ROOT);
        String y = b.trim().toUpperCase(java.util.Locale.ROOT);
        return x.startsWith(y) || y.startsWith(x);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    public String exportAdif(Long logbookId, LocalDateTime start, LocalDateTime end, AuthUser user) {
        accessService.requireRead(logbookId, user);
        LambdaQueryWrapper<Qso> query = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getLogbookId, logbookId)
                .ge(start != null, Qso::getQsoTimeUtc, start)
                .le(end != null, Qso::getQsoTimeUtc, end)
                .orderByAsc(Qso::getQsoTimeUtc);
        // 与列表/CSV 导出保持同一口径：操作员只能导出自己的 QSO。
        if (accessService.OPERATOR.equals(accessService.role(logbookId, user))) {
            query.eq(Qso::getOperatorUserId, user.id());
        }
        List<Qso> list = qsoMapper.selectList(query);
        StringBuilder sb = new StringBuilder(adifHeader());
        for (Qso q : list) {
            sb.append(adifRecord(q));
        }
        return sb.toString();
    }

    /**
     * 增量导出：按主键升序取 {@code id > afterId} 的记录，供 Wavelog 兼容 API 的
     * {@code get_contacts_adif} 做游标式同步。
     *
     * <p><b>调用方负责鉴权</b>：本方法只做数据读写，不校验 {@code logbookIds} 的访问权；
     * 兼容层在调用前已确认这些日志簿属于密钥所有者。</p>
     *
     * @param logbookIds 要导出的日志簿（已鉴权）
     * @param afterId    上次同步到的最大主键，首次传 0
     * @param limit      单次最多返回条数（会被夹在 1~50000）
     * @param band       可选波段过滤，{@code null} 表示不过滤
     */
    public AdifSlice exportSlice(Collection<Long> logbookIds, Collection<Long> stationIds,
                                 long afterId, int limit, String band) {
        if (logbookIds == null || logbookIds.isEmpty()) {
            return new AdifSlice(0, afterId, adifHeader());
        }
        int capped = Math.min(Math.max(limit, 1), 50000);
        List<Qso> list = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                // 指定台站时只导出该台站的 QSO：一本日志簿装的是同一个执照呼号下
                // 所有台站（家/学校/远程台），不按台站过滤就会把别处通联的也算进来
                .in(stationIds != null && !stationIds.isEmpty(), Qso::getStationId, stationIds)
                .gt(Qso::getId, afterId)
                .eq(band != null && !band.isBlank(), Qso::getBand, band)
                .orderByAsc(Qso::getId)
                // limit 已夹取成整数，不存在拼接注入
                .last("LIMIT " + capped));
        StringBuilder sb = new StringBuilder(adifHeader());
        long lastId = afterId;
        for (Qso q : list) {
            sb.append(adifRecord(q));
            lastId = Math.max(lastId, q.getId());
        }
        return new AdifSlice(list.size(), lastId, sb.toString());
    }

    /** 增量导出一页的结果。 */
    public record AdifSlice(int exported, long lastId, String adif) {
    }

    /** ADIF 文件头（含 {@code <EOH>}）。 */
    public String adifHeader() {
        return "ADIF 3.1.8 generated by GBQlog " + props.getVersion() + '\n'
                + tag("ADIF_VER", "3.1.8") + '\n'
                + tag("PROGRAMID", "GBQlog") + '\n'
                + tag("PROGRAMVERSION", props.getVersion()) + '\n'
                + "<EOH>\n\n";
    }

    /** 单条 QSO 的 ADIF 记录（含 {@code <EOR>}）。 */
    public String adifRecord(Qso q) {
        Station st = q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
        return adifRecord(q, st);
    }

    /** 单条 QSO 的 ADIF 记录；station 用于补齐 MY_* 标准字段。 */
    private String adifRecord(Qso q, Station st) {
        StringBuilder r = new StringBuilder();
        append(r, "CALL", q.getCallsign());
        append(r, "QSO_DATE", q.getQsoTimeUtc().format(DATE));
        append(r, "TIME_ON", q.getQsoTimeUtc().format(TIME));
        append(r, "BAND", adifBand(q.getBand()));
        append(r, "FREQ", q.getFreqMhz() == null ? null : q.getFreqMhz().stripTrailingZeros().toPlainString());
        append(r, "MODE", AdifStandard.mode(q.getMode()));
        append(r, "SUBMODE", AdifStandard.submode(q.getSubmode()));
        append(r, "RST_SENT", q.getRstSent());
        append(r, "RST_RCVD", q.getRstRecv());
        append(r, "TX_PWR", q.getTxPower() == null ? null : q.getTxPower().stripTrailingZeros().toPlainString());
        append(r, "GRIDSQUARE", q.getGrid());
        append(r, "LAT", adifLat(q.getLat()));
        append(r, "LON", adifLon(q.getLon()));
        // DXCC 编号缺失时按实体名补：老数据的 dxcc 列是空的，直接导出会让第三方
        // 软件（LoTW、Wavelog）把这条记录当成"没有 DXCC"，奖状统计对不上。
        Integer dxcc = q.getDxcc() == null
                ? DxccEntityCodes.of(dxccNames.en(q.getCountry()))
                : q.getDxcc();
        append(r, "DXCC", dxcc == null ? null : dxcc.toString());
        // ADIF 的 COUNTRY 按互操作口径写英文（LoTW / Wavelog / 第三方日志软件都认）；
        // 标准中文名放 APP_ 私有段，回导时仍能拿到中文。
        append(r, "COUNTRY", dxccNames.en(q.getCountry()));
        append(r, "APP_GBQLOG_COUNTRY_ZH", dxccNames.zh(q.getCountry()));
        append(r, "CONT", q.getCont());
        Integer adifCqz = q.getCqz();
        Integer adifItuz = q.getItuz();
        if ((adifCqz == null || adifItuz == null) && q.getCallsign() != null && !q.getCallsign().isBlank()) {
            DxccService.DxccInfo zoneInfo = dxccService.resolve(q.getCallsign());
            if (adifCqz == null) {
                adifCqz = zoneInfo.cqZone();
            }
            if (adifItuz == null) {
                adifItuz = zoneInfo.ituZone();
            }
        }
        if (xyz.mlxkj.gbqlog.util.ChinaProvinces.isChinaFamily(q.getCountry()) && q.getState() != null) {
            var zone = xyz.mlxkj.gbqlog.util.ChinaProvinces.chooseZone(q.getState(), adifItuz, adifCqz);
            if (zone != null) {
                adifCqz = zone.cq();
                adifItuz = zone.itu();
            }
        }
        append(r, "CQZ", adifCqz == null ? null : adifCqz.toString());
        append(r, "ITUZ", adifItuz == null ? null : adifItuz.toString());
        append(r, "PFX", q.getPfx());
        // 中国相关实体按 ADIF 主行政区代码导出（JX/HE…），中文省名只留在 APP_ 私有段；
        // 港澳台是独立 DXCC 实体，CN_PROVINCE 不包含它们。
        String adifState = q.getState();
        if (xyz.mlxkj.gbqlog.util.ChinaProvinces.isChinaFamily(q.getCountry())) {
            String code = xyz.mlxkj.gbqlog.util.ChinaProvinces.adifCode(adifState);
            if (code != null) {
                adifState = code;
            }
        }
        append(r, "STATE", AdifStandard.state(q.getCountry(), adifState));
        // 地区：ADIF 无标准字段，走 APP_ 私有段（第三方解析器会忽略），
        // 绝不能写进 STATE —— 那会让 LoTW/Wavelog 收到非法的州/省值。
        append(r, "APP_GBQLOG_SUBDIVISION", q.getSubdivision());
        append(r, "CNTY", q.getCnty());
        append(r, "IOTA", q.getIota());
        append(r, "SOTA_REF", q.getSotaRef());
        append(r, "POTA_REF", q.getPotaRef());
        append(r, "WWFF_REF", q.getWwffRef());
        append(r, "QSL_SENT", AdifStandard.qslStatus(q.getQslSent(), "N"));
        append(r, "QSL_SENT_VIA", AdifStandard.via(q.getQslSentVia()));
        append(r, "QSLSDATE", q.getQslSentDate() == null ? null : q.getQslSentDate().format(DATE));
        append(r, "QSL_RCVD", AdifStandard.qslStatus(q.getQslRcvd(), "N"));
        append(r, "QSL_RCVD_VIA", AdifStandard.via(q.getQslRcvdVia()));
        append(r, "QSLRDATE", q.getQslRcvdDate() == null ? null : q.getQslRcvdDate().format(DATE));
        append(r, "LOTW_QSL_SENT", AdifStandard.qslStatus(q.getLotwSent(), "N"));
        append(r, "LOTW_QSL_RCVD", AdifStandard.qslStatus(q.getLotwRcvd(), "N"));
        append(r, "EQSL_QSL_SENT", AdifStandard.qslStatus(q.getEqslSent(), "N"));
        append(r, "EQSL_QSL_RCVD", AdifStandard.qslStatus(q.getEqslRcvd(), "N"));
        append(r, "CONTEST_ID", q.getContestId());
        append(r, "SRX", q.getSrx());
        append(r, "STX", q.getStx());
        append(r, "PROP_MODE", AdifStandard.propMode(q.getPropMode(), q.getSatName()));
        append(r, "SAT_NAME", AdifStandard.satName(q.getSatName()));
        append(r, "SAT_MODE", AdifStandard.submode(q.getSatMode()));
        append(r, "MY_RIG", q.getRig());
        // ADIF：MY_ANTENNA = 本台天线；ANTENNA = 对方天线
        append(r, "MY_ANTENNA", q.getAntenna());
        append(r, "ANTENNA", q.getPeerAntenna());
        append(r, "MY_GRIDSQUARE", q.getMyGrid() != null ? q.getMyGrid()
                : (st == null ? null : st.getGrid()));
        append(r, "MY_LAT", adifLat(q.getMyLat()));
        append(r, "MY_LON", adifLon(q.getMyLon()));
        if (st != null) {
            append(r, "MY_DXCC", st.getDxcc() == null ? null : st.getDxcc().toString());
            append(r, "MY_COUNTRY", dxccNames.en(st.getCountry()));
            append(r, "MY_CQ_ZONE", st.getCqZone() == null ? null : st.getCqZone().toString());
            append(r, "MY_ITU_ZONE", st.getItuZone() == null ? null : st.getItuZone().toString());
            // MY_STATE 用 ADIF 主行政区代码；中国台站由中文省名转 JX/HE 等
            append(r, "MY_STATE", AdifStandard.state(st.getCountry(), st.getState()));
        }
        append(r, "STATION_CALLSIGN", q.getStationCallsign());
        append(r, "OPERATOR", q.getOperatorCallsign());
        append(r, "NAME", q.getName());
        append(r, "QTH", q.getQth());
        append(r, "EMAIL", q.getEmail());
        append(r, "QSL_VIA", q.getQslVia());
        append(r, "COMMENT", q.getRemark());
        append(r, "NOTES", q.getNotes());
        // —— 自定义扩展（ADIF 无标准字段承载「通联确认 / 卡片签收」）——
        // 采用 ADIF 规范的 APP_<PROGRAMID>_<FIELD> 命名，第三方软件会忽略而非报错
        append(r, "APP_GBQLOG_CONFIRM_SOURCE", q.getConfirmSource());
        append(r, "APP_GBQLOG_CONFIRM_AT", q.getConfirmedAt() == null ? null : q.getConfirmedAt().format(TS));
        append(r, "APP_GBQLOG_CONFIRM_NOTE", q.getConfirmNote());
        append(r, "APP_GBQLOG_SIGNED_AT", q.getSignedAt() == null ? null : q.getSignedAt().format(TS));
        append(r, "APP_GBQLOG_CARD_NEED", numericCardNeed(q.getCardNeed()));
        r.append("<EOR>\n\n");
        return r.toString();
    }

    /** 委托给纯函数解析器，保留该方法以便既有调用方与测试使用。 */
    public List<Map<String, String>> parse(String content) {
        return xyz.mlxkj.gbqlog.util.AdifParser.parse(content);
    }

    private LocalDateTime parseTime(Map<String, String> r) {
        String date = r.get("QSO_DATE");
        String time = first(r.get("TIME_ON"), r.get("TIME"));
        if (date == null || time == null) {
            return null;
        }
        try {
            String d = date.replace("-", "").trim();
            String t = time.replace(":", "").trim();
            if (t.length() == 4) {
                t = t + "00";
            }
            return LocalDateTime.parse(d + t, DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        } catch (Exception e) {
            return null;
        }
    }

    private double[] adifLatLon(Map<String, String> r) {
        String lat = r.get("LAT");
        String lon = r.get("LON");
        if (lat == null || lon == null) {
            return null;
        }
        try {
            return new double[]{adifCoord(lat, 'N', 'S'), adifCoord(lon, 'E', 'W')};
        } catch (Exception e) {
            return null;
        }
    }

    private double adifCoord(String raw, char positive, char negative) {
        String v = raw.trim().toUpperCase(Locale.ROOT);
        char sign = v.charAt(0);
        double deg;
        if (sign == positive || sign == negative) {
            String rest = v.substring(1).trim();
            String[] parts = rest.split("\\s+");
            deg = Double.parseDouble(parts[0]);
            if (parts.length > 1) {
                deg += Double.parseDouble(parts[1]) / 60.0;
            }
            if (parts.length > 2) {
                deg += Double.parseDouble(parts[2]) / 3600.0;
            }
            return sign == negative ? -deg : deg;
        }
        return Double.parseDouble(v);
    }

    private String tag(String name, String value) {
        return "<" + name + ":" + value.getBytes(StandardCharsets.UTF_8).length + ">" + value;
    }

    /** ADIF 没有「面交」值，内部 H 导出为 Direct(D)。 */
    private static String adifVia(String via) {
        return "H".equalsIgnoreCase(via) ? "D" : via;
    }

    private void append(StringBuilder sb, String name, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        sb.append(tag(name, value)).append(' ');
    }

    private String toExtra(Map<String, String> r) {
        Map<String, String> extra = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : r.entrySet()) {
            if (e.getKey().startsWith("APP_") || e.getKey().startsWith("MY_")) {
                extra.put(e.getKey(), e.getValue());
            }
        }
        if (extra.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(extra);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * ADIF BAND 枚举以小写字母结尾（20m / 2m / 70cm），高频段还有 1.25m 这类写法。
     * 历史数据与部分第三方软件会写成 20M，导入/导出时统一归一化，避免不合规。
     */
    private static String adifBand(String v) {
        return v == null || v.isBlank() ? null : v.trim().toLowerCase(Locale.ROOT);
    }

    /** ADIF LAT/LON：N 29 12.500 / E 116 45.000，保留到 3 位分。 */
    private static String adifLat(java.math.BigDecimal v) {
        return adifCoord(v, 'N', 'S');
    }

    private static String adifLon(java.math.BigDecimal v) {
        return adifCoord(v, 'E', 'W');
    }

    private static String adifCoord(java.math.BigDecimal value, char positive, char negative) {
        if (value == null) return null;
        double abs = Math.abs(value.doubleValue());
        int deg = (int) Math.floor(abs);
        double minutes = (abs - deg) * 60.0;
        String m = String.format(Locale.ROOT, "%.3f", minutes);
        return (value.signum() < 0 ? negative : positive) + " " + deg + " " + m;
    }

    /**
     * 卡片需求统一成老版本的 0/1/2 数值语义：
     * 0 无需卡片 / 1 需要卡片 / 2 先前已交换过。兼容历史数据里的 Y/N。
     */
    private static String numericCardNeed(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        return switch (v.trim().toUpperCase(Locale.ROOT)) {
            case "0", "N", "NO", "不需要", "无需", "无需卡片" -> "0";
            case "1", "Y", "YES", "需要", "需要卡片" -> "1";
            case "2", "已交换", "先前已交换", "已交换过" -> "2";
            default -> null;
        };
    }

    private static String first(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    private static String one(String v, String fallback) {
        return v == null || v.isBlank() ? fallback : v.trim().substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private static BigDecimal decimal(String v) {
        try {
            return v == null || v.isBlank() ? null : new BigDecimal(v.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static Integer integer(String v) {
        try {
            return v == null || v.isBlank() ? null : Integer.valueOf(v.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate firstDate(String... values) {
        for (String v : values) {
            LocalDate d = date(v);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static LocalDate date(String v) {
        try {
            return v == null || v.isBlank() ? null : LocalDate.parse(v.trim(), DATE);
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析自定义扩展里的时间戳：兼容 ADIF 的 yyyyMMddHHmmss 与 ISO-8601 */
    private static LocalDateTime time(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        String s = v.trim();
        try {
            if (s.length() >= 14 && s.chars().allMatch(Character::isDigit)) {
                return LocalDateTime.parse(s.substring(0, 14), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
            }
            return LocalDateTime.parse(s.replace(' ', 'T'));
        } catch (Exception e) {
            return null;
        }
    }
}
