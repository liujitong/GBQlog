package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.CardExchange;
import xyz.mlxkj.gbqlog.domain.entity.Device;
import xyz.mlxkj.gbqlog.domain.entity.FrequencyPreset;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.domain.entity.UserAddress;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.CardExchangeMapper;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.FrequencyPresetMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.QslImageMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.mapper.UserAddressMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 老版本（hamlogbook，Spring Boot 2 那套）整库导入。
 *
 * <p>老库是 MySQL 的 {@code mysqldump}，表名/列名与新版本完全不同：
 * {@code log}（通联）、{@code station}、{@code card}、{@code mail}、{@code confirm}、
 * {@code device}、{@code freq}、{@code addr}、{@code qsl}。新版本的装向导原先只能吃
 * 「新 schema 的 mysqldump」，把这份老转储直接上传会被清成 0 张表。</p>
 *
 * <p>这里按老库语义逐表迁移，全部落在当前管理员名下：</p>
 * <ul>
 *   <li>一个老台站 → 一个台站 + 一本日志簿（沿用「一台站一本」）；</li>
 *   <li>{@code log} → {@code qso}：本台呼号取导入时指定的呼号，频率字段允许是数字、
 *       频率预设名或卫星名；时间按北京时间 −8h 转 UTC；</li>
 *   <li>{@code confirm} → 通联确认；{@code mail}/{@code qsl} → 寄出卡与卡片图片；
 *       {@code card} → 卡片往来账；{@code device}/{@code freq} → 设备与频率预设；
 *       {@code addr} → 管理员通信地址。</li>
 * </ul>
 *
 * <p>老库没有「本台呼号」这一列，所以导入必须指定一个已登记到当前管理员名下的呼号；
 * 个别老台站是 {@code /5} 操作时，用 {@code suffixStations} 指定台站 id（逗号分隔），
 * 这些台站会记成 {@code 呼号/5}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LegacyDumpService {

    @org.springframework.beans.factory.annotation.Value("${gbqlog.legacy-import.enforce-guard:true}")
    private boolean enforceLegacyGuard;

    private static final long MAX_BYTES = 64L * 1024 * 1024;

    private static final Pattern INSERT = Pattern.compile(
            "INSERT\\s+INTO\\s+`?(\\w+)`?\\s+VALUES\\s+(.*?);\\s*\\n", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** 老库 log.freq 允许直接写卫星名，按下行波段归类（与交付包生成脚本一致）。 */
    private static final Map<String, String> SAT_BAND = Map.of(
            "ARISS", "2m", "SO-50", "2m", "SO-124", "2m", "AO-123", "2m",
            "PO-101", "2m", "RS-44", "70cm");

    /** 老库用固定的台站 id 表示 /5 操作；这是老系统自己的约定，不是猜出来的。 */
    private static final List<String> DEFAULT_SUFFIX_STATIONS = List.of("1", "16");

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final CallsignMapper callsignMapper;
    private final StationMapper stationMapper;
    private final LogbookMapper logbookMapper;
    private final DeviceMapper deviceMapper;
    private final FrequencyPresetMapper frequencyPresetMapper;
    private final QsoMapper qsoMapper;
    private final QslCardMapper qslCardMapper;
    private final QslImageMapper qslImageMapper;
    private final CardExchangeMapper cardExchangeMapper;
    private final UserAddressMapper userAddressMapper;
    private final QsoService qsoService;
    private final DxccService dxccService;
    private final AuditService auditService;

    /**
     * 导入老版本 mysqldump。
     *
     * @param file            老库导出的 .sql
     * @param callsign        本台呼号（必须已登记在当前管理员名下）
     * @param suffixStations  需要记成 {@code /5} 的老台站 id，逗号分隔；空则用老系统约定（1、16）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importOldDump(MultipartFile file, String callsign,
                                             String suffixStations, AuthUser user) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择老版本导出的 .sql 文件");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BizException(400, "文件超过 64MB，请在数据库端先裁剪历史数据");
        }
        String text;
        try {
            text = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new BizException(400, "读取文件失败：" + e.getMessage());
        }
        if (!text.contains("CREATE TABLE `log`") && !text.contains("INSERT INTO `log`")) {
            throw new BizException(400,
                    "这不是老版本 logbook 的 mysqldump（缺少 log 表）。"
                            + "新版本自己的数据请用「导入数据脚本」；单条 ADIF 用「导入 ADIF」。");
        }

        String base = callsign == null ? "" : callsign.trim().toUpperCase(Locale.ROOT);
        if (base.isEmpty()) {
            throw new BizException(400, "请填写老数据对应的本台呼号（需先在「资源 - 呼号」登记）");
        }
        base = stripSuffix(base);
        Callsign bound = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, base));
        if (bound == null) {
            throw new BizException(400, "呼号 " + base + " 尚未登记，请先由系统管理员在「资源 - 呼号」中添加");
        }
        if (!user.isAdmin() && !bound.getUserId().equals(user.id())) {
            throw new BizException(403, "呼号 " + base + " 不属于当前账号");
        }

        // 老版本整库导入只在初始化空库阶段允许；已有日志簿后只能走新版本数据脚本 / ADIF
        if (enforceLegacyGuard && qsoMapper.selectCount(null) > 0) {
            throw new BizException(400, "老版本整库导入仅限初始化空库；已有通联数据请使用新版本数据脚本或 ADIF 导入");
        }
        Map<String, List<String[]>> tables = parseTables(text);
        List<String[]> stations = rows(tables, "station");
        List<String[]> logs = rows(tables, "log");
        if (logs.isEmpty()) {
            throw new BizException(400, "老库 log 表没有数据，没什么可导入的");
        }

        List<String> suffixIds = new ArrayList<>();
        if (suffixStations != null && !suffixStations.isBlank()) {
            for (String s : suffixStations.split(",")) {
                if (!s.isBlank()) {
                    suffixIds.add(s.trim());
                }
            }
        } else {
            suffixIds.addAll(DEFAULT_SUFFIX_STATIONS);
        }

        clearBusinessTables();

        // ---- 台站 + 日志簿 ----
        Map<String, Station> stationByOldId = new LinkedHashMap<>();
        Map<String, Logbook> logbookByOldId = new LinkedHashMap<>();
        Map<Long, Integer> qsoCount = new HashMap<>();
        // 一个执照呼号一本：老库按台站存的日志簿，导入时统一并到呼号本
        Map<String, Logbook> logbookByCall = new HashMap<>();
        for (String[] r : stations) {
            if (r.length < 2) {
                continue;
            }
            String oldId = clean(r[0]);
            String name = clean(r[1]);
            String grid = upper(clean(r.length > 2 ? r[2] : null));
            double[] ll = parseLatLon(clean(r.length > 3 ? r[3] : null));
            String note = clean(r.length > 4 ? r[4] : null);
            String suffix = suffixIds.contains(oldId) ? "/5" : "";
            String full = base + suffix;

            Station st = new Station();
            st.setOwnerUserId(bound.getUserId());
            st.setCallsignId(bound.getId());
            st.setBaseCallsign(base);
            st.setCallsignSuffix(suffix.isEmpty() ? null : suffix);
            st.setCallsign(full);
            st.setName(name == null || name.isBlank() ? full : name);
            st.setGrid(grid);
            if (ll != null) {
                st.setLatitude(BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                st.setLongitude(BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP));
            }
            st.setQth(st.getName());
            st.setNote(note);
            // 老库把 POTA 编号写在台站备注里（如 CN-0954）；识别后作为台站 POTA 属性
            String potaRef = findPotaRef(note);
            st.setPotaRef(potaRef);
            st.setState(null);
            // 台站也要回填 DXCC/CQ/ITU：地图台站标记与资源页的旗帜都靠它
            DxccService.DxccInfo info = dxccService.resolve(full);
            st.setDxcc(info.code());
            st.setCountry(info.entity());
            st.setCqZone(info.cqZone());
            st.setItuZone(info.ituZone());
            st.setUpdatedAt(Times.now());
            stationMapper.insert(st);
            stationByOldId.put(oldId, st);

            Logbook lb = logbookByCall.computeIfAbsent(base, call -> {
                Logbook created = new Logbook();
                created.setStationId(st.getId());
                created.setCallsign(call);
                created.setName(call);
                created.setDescription("老版本 logbook 导入（按执照呼号归一）");
                created.setVisibility("PRIVATE");
                created.setCreatedBy(bound.getUserId());
                created.setQsoCount(0);
                created.setCreatedAt(Times.now());
                created.setUpdatedAt(Times.now());
                logbookMapper.insert(created);
                created.setPublicSlug("lb" + created.getId());
                logbookMapper.updateById(created);
                qsoCount.put(created.getId(), 0);
                return created;
            });
            logbookByOldId.put(oldId, lb);
        }

        // ---- 设备 / 频率预设 ----
        Map<String, BigDecimal[]> presets = new HashMap<>();
        for (String[] r : rows(tables, "freq")) {
            if (r.length < 2) {
                continue;
            }
            String name = clean(r[0]);
            BigDecimal tx = decimal(clean(r[1]));
            BigDecimal rx = decimal(clean(r.length > 2 ? r[2] : null));
            if (name == null) {
                continue;
            }
            if (tx != null) {
                presets.put(name.toLowerCase(Locale.ROOT).replace(" ", ""), new BigDecimal[]{tx, rx});
            }
            FrequencyPreset p = new FrequencyPreset();
            p.setOwnerUserId(bound.getUserId());
            p.setName(name);
            p.setFreqTx(tx);
            p.setFreqRx(rx);
            p.setMode(upper(clean(r.length > 3 ? r[3] : null)));
            p.setNote(clean(r.length > 4 ? r[4] : null));
            p.setCreatedAt(Times.now());
            p.setUpdatedAt(Times.now());
            frequencyPresetMapper.insert(p);
        }

        // ---- 确认记录（老 logid → 确认时间/卡片需求） ----
        Map<String, String[]> confirmByLog = new HashMap<>();
        for (String[] r : rows(tables, "confirm")) {
            if (r.length >= 2) {
                confirmByLog.put(clean(r[0]), r);
            }
        }

        // ---- 通联 ----
        Map<String, Long> qsoIdByOldLog = new HashMap<>();
        int imported = 0;
        Map<String, Device> deviceByDno = new HashMap<>();
        for (String[] r : rows(tables, "device")) {
            if (r.length >= 2) {
                Device dev = new Device();
            dev.setOwnerUserId(bound.getUserId());
            dev.setDno(clean(r[0]));
            dev.setName(clean(r[1]));
            dev.setSerialNo(clean(r.length > 2 ? r[2] : null));
            dev.setCreatedAt(Times.now());
            dev.setUpdatedAt(Times.now());
            deviceMapper.insert(dev);
            deviceByDno.put(clean(r[0]), dev);
            }
        }
        for (String[] r : logs) {
            if (r.length < 18) {
                continue;
            }
            String oldId = clean(r[0]);
            String oldStationId = clean(r[17]);
            Station st = stationByOldId.get(oldStationId);
            Logbook lb = logbookByOldId.get(oldStationId);
            if (st == null || lb == null) {
                // 台站被删过、日志还在：按原 id 补建「老台站 N」，别把出处并到别的台站
                String synthName = "老台站 " + oldStationId;
                String suffix = suffixIds.contains(oldStationId) ? "/5" : "";
                String full = base + suffix;
                Station ns = new Station();
                ns.setOwnerUserId(bound.getUserId());
                ns.setCallsignId(bound.getId());
                ns.setBaseCallsign(base);
                ns.setCallsignSuffix(suffix.isEmpty() ? null : suffix);
                ns.setCallsign(full);
                ns.setName(synthName);
                ns.setQth(synthName);
                ns.setNote("老版本已删除的台站（id=" + oldStationId + "），按日志补建");
                ns.setUpdatedAt(Times.now());
                stationMapper.insert(ns);
                stationByOldId.put(oldStationId, ns);

                final Station fns = ns;
                Logbook nl = logbookByCall.computeIfAbsent(base, call -> {
                    Logbook created = new Logbook();
                    created.setStationId(fns.getId());
                    created.setCallsign(call);
                    created.setName(call);
                    created.setDescription("老版本 logbook 导入（按执照呼号归一）");
                    created.setVisibility("PRIVATE");
                    created.setCreatedBy(bound.getUserId());
                    created.setQsoCount(0);
                    created.setCreatedAt(Times.now());
                    created.setUpdatedAt(Times.now());
                    logbookMapper.insert(created);
                    created.setPublicSlug("lb" + created.getId());
                    logbookMapper.updateById(created);
                    qsoCount.put(created.getId(), 0);
                    return created;
                });
                logbookByOldId.put(oldStationId, nl);
                st = ns;
                lb = nl;
            }
            String peer = upper(clean(r[1]));
            if (peer == null || peer.isBlank()) {
                continue;
            }
            LocalDateTime utc = localToUtc(clean(r[6]));
            if (utc == null) {
                continue;
            }
            String freqText = clean(r[2]);
            BigDecimal freq = decimal(freqText);
            String band = null;
            String satName = null;
            String satKey = freqText == null ? null : freqText.trim().toUpperCase(Locale.ROOT);
            boolean isSat = satKey != null && SAT_BAND.containsKey(satKey);
            if (freq != null) {
                band = bandOf(freq);
            } else if (freqText != null) {
                String key = freqText.toLowerCase(Locale.ROOT).replace(" ", "");
                BigDecimal[] p = presets.get(key);
                if (p != null) {
                    freq = p[0];
                    band = bandOf(freq);
                } else if (isSat) {
                    band = SAT_BAND.get(satKey);
                    satName = satKey;
                }
            }
            // 频率预设里也有卫星名时，频率照样取预设，但卫星名不能丢
            if (isSat && satName == null) {
                satName = satKey;
                if (band == null) {
                    band = SAT_BAND.get(satKey);
                }
            }

            Qso q = new Qso();
            q.setCallsign(peer);
            q.setQsoTimeUtc(utc);
            q.setMode(upper(clean(r[3])));
            q.setBand(band);
            q.setFreqMhz(freq);
            q.setRstSent(clean(r[7]));
            q.setRstRecv(clean(r[8]));
            q.setTxPower(parsePower(clean(r[9])));
            q.setRxPower(parsePower(clean(r[10])));
            q.setGrid(upper(clean(r[12])));
            double[] ll = parseLatLon(clean(r[13]));
            if (ll != null) {
                q.setLat(BigDecimal.valueOf(ll[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                q.setLon(BigDecimal.valueOf(ll[1]).setScale(6, java.math.RoundingMode.HALF_UP));
            }
            q.setSatName(xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(satName));
            // 老库只记卫星名、不记传播方式：这里统一补成 SAT
            q.normalizeSatellitePropMode();
            q.setQslSent(qslSent(clean(r[14])));
            q.setQslRcvd(qslRcvd(clean(r[15])));
            String remark = clean(r[16]);
            if (remark != null && !"null".equalsIgnoreCase(remark)) {
                q.setRemark(remark);
            }
            String dno = clean(r[4]);
            Device dev = deviceByDno.get(dno);
            if (dev != null) {
                q.setDeviceId(dev.getId());
                q.setRig(dev.getName());
            }
            q.setAntenna(clean(r[5]));
            q.setStationCallsign(st.getCallsign());
            q.setStationId(st.getId());
            if (st.getPotaRef() != null) {
                q.setPotaRef(st.getPotaRef());
            }
            q.setLogbookId(lb.getId());
            q.setOperatorUserId(bound.getUserId());
            q.setOperatorCallsign(st.getCallsign());

            String[] conf = confirmByLog.get(oldId);
            if (conf != null) {
                LocalDateTime at = localToUtc(clean(conf.length > 1 ? conf[1] : null));
                if (at != null) {
                    q.setConfirmedAt(at);
                    q.setConfirmSource("IMPORT");
                }
                String need = clean(conf.length > 2 ? conf[2] : null);
                if (need != null && !need.isBlank()) {
                    q.setCardNeed(need);
                }
            }

            qsoService.insertBatchItem(q, lb, st);
            qsoIdByOldLog.put(oldId, q.getId());
            imported++;
            qsoCount.merge(lb.getId(), 1, Integer::sum);
        }

        // ---- 寄出卡（mail）+ 卡片图片（qsl） ----
        Map<String, String> qslImages = new HashMap<>();
        for (String[] r : rows(tables, "qsl")) {
            if (r.length >= 2 && clean(r[0]) != null) {
                String code = clean(r[0]);
                String link = clean(r[1]);
                qslImages.put(code, link);
                if (code != null && link != null && qslImageMapper.selectCount(
                        com.baomidou.mybatisplus.core.toolkit.Wrappers.<xyz.mlxkj.gbqlog.domain.entity.QslImage>lambdaQuery()
                                .eq(xyz.mlxkj.gbqlog.domain.entity.QslImage::getCode, code)) == 0) {
                    xyz.mlxkj.gbqlog.domain.entity.QslImage img = new xyz.mlxkj.gbqlog.domain.entity.QslImage();
                    img.setCode(code);
                    img.setName(code);
                    img.setImageUrl(link);
                    img.setNote("老版本 QSL 卡片管理导入");
                    qslImageMapper.insert(img);
                }
            }
        }
        int cards = 0;
        for (String[] r : rows(tables, "mail")) {
            if (r.length < 3) {
                continue;
            }
            Long qsoId = qsoIdByOldLog.get(clean(r[0]));
            if (qsoId == null) {
                continue;
            }
            Qso q = qsoMapper.selectById(qsoId);
            if (q == null) {
                continue;
            }
            String track = clean(r.length > 3 ? r[3] : null);
            QslCard c = new QslCard();
            c.setQslNo("LEGACY-" + clean(r[0]) + "-" + (cards + 1));
            c.setLogbookId(q.getLogbookId());
            c.setQsoId(qsoId);
            c.setDirection("OUT");
            c.setContactCallsign(q.getCallsign());
            c.setOperatorUserId(bound.getUserId());
            String way = QslService.normalizeMailWay(clean(r[1]));
            c.setMailWay(way);
            String mailNo = clean(r[2]);
            if (QslService.MAIL_REGISTERED.equals(way)) {
                c.setMailNo(mailNo);
                c.setTrackingNo(null);
            } else if (QslService.MAIL_COURIER.equals(way)) {
                c.setMailNo(mailNo);
                c.setTrackingNo(null);
            } else {
                c.setMailNo(null);
                c.setTrackingNo(null);
            }
            c.setNote(track);
            String qslNo = clean(r.length > 4 ? r[4] : null);
            c.setLegacyQslNo(qslNo);
            if (qslNo != null) {
                c.setImageCode(qslNo);
                c.setImageUrl(qslImages.get(qslNo));
            }
            boolean signed = track != null && track.contains("签收");
            c.setStatus(signed ? "SIGNED" : "SENT");
            c.setSentAt(firstMailTime(track));
            c.setSignedAt(signed ? lastMailTime(track) : null);
            c.setCreatedAt(Times.now());
            c.setUpdatedAt(Times.now());
            qslCardMapper.insert(c);
            cards++;
        }

        // ---- 卡片往来账 ----
        Long defaultLogbookId = logbookByOldId.values().stream().findFirst()
                .map(Logbook::getId).orElse(null);
        int exchanges = 0;
        for (String[] r : rows(tables, "card")) {
            if (r.length < 2 || defaultLogbookId == null) {
                continue;
            }
            String call = upper(clean(r[0]));
            if (call == null || call.isBlank()) {
                continue;
            }
            CardExchange e = new CardExchange();
            e.setLogbookId(defaultLogbookId);
            e.setCallsign(call);
            e.setReceive("1".equals(clean(r[1])) ? "Y" : "N");
            e.setSend("1".equals(clean(r[2])) ? "Y" : "N");
            e.setCardCount(integer(clean(r.length > 4 ? r[4] : null)));
            e.setUpdatedAt(Times.now());
            cardExchangeMapper.insert(e);
            exchanges++;
        }

        // ---- 通信地址 ----
        List<String[]> adds = rows(tables, "addr");
        if (!adds.isEmpty()) {
            String[] a = adds.get(0);
            UserAddress addr = userAddressMapper.selectById(bound.getUserId());
            boolean addrExists = addr != null;
            if (!addrExists) {
                addr = new UserAddress();
            }
            addr.setUserId(bound.getUserId());
            addr.setName(clean(a.length > 3 ? a[3] : null));
            addr.setAddress(clean(a.length > 1 ? a[1] : null));
            addr.setTelephone(clean(a.length > 2 ? a[2] : null));
            addr.setZipCode(clean(a.length > 4 ? a[4] : null));
            addr.setUpdatedAt(Times.now());
            if (addrExists) {
                userAddressMapper.updateById(addr);
            } else {
                userAddressMapper.insert(addr);
            }
        }

        // ---- 回写计数 ----
        for (Map.Entry<String, Logbook> en : logbookByOldId.entrySet()) {
            Integer n = qsoCount.get(en.getValue().getId());
            jdbc.update("UPDATE logbook SET qso_count = ? WHERE id = ?",
                    n == null ? 0 : n, en.getValue().getId());
        }

        auditService.log("LEGACY_IMPORT", "setup", null,
                "老版本 mysqldump 导入：台站 " + stationByOldId.size() + "、QSO " + imported
                        + "、寄出卡 " + cards + "、往来账 " + exchanges);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("format", "legacy-hamlogbook");
        out.put("callsign", base);
        out.put("stations", stationByOldId.size());
        out.put("logbooks", logbookByOldId.size());
        out.put("qsoCount", imported);
        out.put("devices", rows(tables, "device").size());
        out.put("frequencyPresets", rows(tables, "freq").size());
        out.put("qslCards", cards);
        out.put("cardExchange", exchanges);
        out.put("message", "已导入老版本数据：QSO " + imported + " 条");
        return out;
    }

    private void clearBusinessTables() {
        jdbc.execute("DELETE FROM qsl_card");
        jdbc.execute("DELETE FROM card_exchange");
        jdbc.execute("DELETE FROM qso");
        jdbc.execute("DELETE FROM logbook_operator");
        jdbc.execute("DELETE FROM logbook");
        jdbc.execute("DELETE FROM station");
        jdbc.execute("DELETE FROM device");
        jdbc.execute("DELETE FROM frequency_preset");
    }

    // ------------------------------------------------------------------ 解析

    private Map<String, List<String[]>> parseTables(String sql) {
        Map<String, List<String[]>> out = new HashMap<>();
        Matcher m = INSERT.matcher(sql);
        while (m.find()) {
            String table = m.group(1).toLowerCase(Locale.ROOT);
            List<String[]> rows = out.computeIfAbsent(table, k -> new ArrayList<>());
            rows.addAll(parseTuples(m.group(2)));
        }
        return out;
    }

    private static List<String[]> parseTuples(String values) {
        List<String[]> out = new ArrayList<>();
        int i = 0;
        int n = values.length();
        while (i < n) {
            while (i < n && values.charAt(i) != '(') {
                i++;
            }
            if (i >= n) {
                break;
            }
            i++;
            List<String> cols = new ArrayList<>();
            StringBuilder buf = new StringBuilder();
            boolean quoted = false;
            boolean escaped = false;
            boolean done = false;
            while (i < n && !done) {
                char c = values.charAt(i);
                if (escaped) {
                    buf.append(switch (c) {
                        case 'n' -> '\n';
                        case 't' -> '\t';
                        case 'r' -> '\r';
                        case '0' -> '\0';
                        default -> c;
                    });
                    escaped = false;
                    i++;
                } else if (c == '\\') {
                    escaped = true;
                    i++;
                } else if (quoted) {
                    if (c == '\'') {
                        quoted = false;
                    } else {
                        buf.append(c);
                    }
                    i++;
                } else if (c == '\'') {
                    quoted = true;
                    i++;
                } else if (c == ',') {
                    cols.add(buf.toString());
                    buf.setLength(0);
                    i++;
                } else if (c == ')') {
                    cols.add(buf.toString());
                    out.add(cols.toArray(new String[0]));
                    done = true;
                    i++;
                } else {
                    buf.append(c);
                    i++;
                }
            }
        }
        return out;
    }

    private static List<String[]> rows(Map<String, List<String[]>> tables, String name) {
        return tables.getOrDefault(name, List.of());
    }

    private static String clean(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : s;
    }

    private static String upper(String s) {
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static BigDecimal decimal(String s) {
        if (s == null) {
            return null;
        }
        try {
            return new BigDecimal(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** "5W" / "5" / "100W" → 5 / 5 / 100；"N/A" 等返回 null。 */
    private static final java.util.regex.Pattern POTA_REF =
            java.util.regex.Pattern.compile("([A-Z]{2}-\\d{3,5})");

    private static String findPotaRef(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        java.util.regex.Matcher m = POTA_REF.matcher(text.toUpperCase(java.util.Locale.ROOT));
        return m.find() ? m.group(1) : null;
    }

    private static BigDecimal parsePower(String s) {
        if (s == null) {
            return null;
        }
        String v = s.toUpperCase(Locale.ROOT).replace("W", "").trim();
        return decimal(v);
    }

    private static Integer integer(String s) {
        try {
            return s == null ? null : Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double[] parseLatLon(String s) {
        if (s == null) {
            return null;
        }
        String[] parts = s.split(",");
        if (parts.length < 2) {
            return null;
        }
        try {
            return new double[]{Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDateTime localToUtc(String s) {
        if (s == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(s, LOCAL).minusHours(8);
        } catch (Exception e) {
            return null;
        }
    }

    /** 频率 → ADIF 波段名；与前端 band 表保持同一口径（只覆盖 HF/VHF/UHF 常用段）。 */
    private static String bandOf(BigDecimal mhz) {
        double f = mhz.doubleValue();
        if (f >= 1.8 && f <= 2.0) return "160m";
        if (f >= 3.5 && f <= 4.0) return "80m";
        if (f >= 5.3 && f <= 5.4) return "60m";
        if (f >= 7.0 && f <= 7.3) return "40m";
        if (f >= 10.1 && f <= 10.15) return "30m";
        if (f >= 14.0 && f <= 14.35) return "20m";
        if (f >= 18.068 && f <= 18.168) return "17m";
        if (f >= 21.0 && f <= 21.45) return "15m";
        if (f >= 24.89 && f <= 24.99) return "12m";
        if (f >= 28.0 && f <= 29.7) return "10m";
        if (f >= 50 && f <= 54) return "6m";
        if (f >= 70 && f <= 71) return "4m";
        if (f >= 144 && f <= 148) return "2m";
        if (f >= 430 && f <= 440) return "70cm";
        if (f >= 1240 && f <= 1300) return "23cm";
        return null;
    }

    private static String qslSent(String code) {
        return code != null && List.of("2", "3", "4").contains(code) ? "Y" : "N";
    }

    private static String qslRcvd(String code) {
        return code != null && List.of("1", "2").contains(code) ? "Y" : "N";
    }

    /** mail_track 是「时间 + 状态」的多行文本，取第一行时间当寄出时间。 */
    private static LocalDateTime firstMailTime(String track) {
        return mailTime(track, true);
    }

    private static LocalDateTime lastMailTime(String track) {
        return mailTime(track, false);
    }

    private static LocalDateTime mailTime(String track, boolean first) {
        if (track == null) {
            return null;
        }
        List<LocalDateTime> times = new ArrayList<>();
        for (String line : track.split("\\R")) {
            Matcher m = Pattern.compile("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})\\s+(\\d{1,2}):(\\d{2}):(\\d{2})")
                    .matcher(line);
            if (m.find()) {
                try {
                    times.add(LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                            Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)),
                            Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6))).minusHours(8));
                } catch (Exception ignored) {
                    // 单行解析失败不影响其它行
                }
            }
        }
        if (times.isEmpty()) {
            return null;
        }
        return first ? times.get(0) : times.get(times.size() - 1);
    }

    private static String stripSuffix(String call) {
        int i = call.indexOf('/');
        return i > 0 ? call.substring(0, i) : call;
    }
}