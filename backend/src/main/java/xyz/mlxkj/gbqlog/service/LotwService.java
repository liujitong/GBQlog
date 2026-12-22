package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.dto.LotwFixDtos;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.LotwAccount;
import xyz.mlxkj.gbqlog.domain.entity.LotwCert;
import xyz.mlxkj.gbqlog.domain.entity.LotwRunLog;
import xyz.mlxkj.gbqlog.domain.entity.LotwStationMismatch;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.LotwAccountMapper;
import xyz.mlxkj.gbqlog.mapper.LotwCertMapper;
import xyz.mlxkj.gbqlog.mapper.LotwRunLogMapper;
import xyz.mlxkj.gbqlog.mapper.LotwStationMismatchMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.AdifParser;
import xyz.mlxkj.gbqlog.util.CryptoUtil;

import static xyz.mlxkj.gbqlog.util.Texts.truncate;
import static xyz.mlxkj.gbqlog.util.Texts.upper;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import javax.security.auth.x500.X500Principal;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * LoTW（Logbook of the World）同步服务。
 *
 * <p>设计取自 wavelog：签名完全在本地完成（{@link LotwSigner}），
 * 上传走 ARRL 的匿名接收端，下载走 {@code lotwreport.adi} 并复用本站的 ADIF 解析器。</p>
 *
 * <p>之所以不用 TQSL：TQSL 只是「拼签名串 + SHA1withRSA + gzip」的封装，
 * JDK 原生就能做。省掉外部程序后，Docker 镜像不需要额外安装、跨平台也没有路径问题。</p>
 */
@Service
@RequiredArgsConstructor
public class LotwService {

    private static final Logger log = LoggerFactory.getLogger(LotwService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    private final LotwCertMapper certMapper;
    private final LotwStationMismatchMapper mismatchMapper;
    private final LotwRunLogMapper runLogMapper;
    private final LotwAccountMapper accountMapper;
    private final QsoMapper qsoMapper;
    private final StationMapper stationMapper;
    private final LogbookMapper logbookMapper;
    private final LogbookService logbookService;
    private final AuditService auditService;
    private final AppProperties props;
    /** 上传是「先 HTTP 后回写」，回写时用它开短事务，不把网络等待包进事务 */
    private final PlatformTransactionManager transactionManager;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // ================================================================ 证书

    /** 导入 .p12 证书；私钥加密后入库，明文不落盘、不出接口。 */
    @Transactional
    public Map<String, Object> importCertificate(MultipartFile file, String password, AuthUser user) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择 .p12 证书文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".p12") && !name.endsWith(".pfx")) {
            throw new BizException(400, "证书格式应为 .p12 / .pfx");
        }
        char[] pass = password == null ? new char[0] : password.toCharArray();
        try {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(new ByteArrayInputStream(file.getBytes()), pass);

            String alias = null;
            PrivateKey key = null;
            X509Certificate cert = null;
            Enumeration<String> aliases = ks.aliases();
            while (aliases.hasMoreElements()) {
                String a = aliases.nextElement();
                if (!ks.isKeyEntry(a)) {
                    continue;
                }
                java.security.cert.Certificate c = ks.getCertificate(a);
                if (c instanceof X509Certificate x) {
                    alias = a;
                    key = (PrivateKey) ks.getKey(a, pass);
                    cert = x;
                    break;
                }
            }
            if (key == null || cert == null) {
                throw new BizException(400, "证书中没有可用的私钥，请确认是 LoTW 导出的 .p12");
            }

            String callsign = extractCallsign(cert);
            Integer dxcc = extractDxcc(cert);
            LocalDate expires = cert.getNotAfter().toInstant()
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate();
            LocalDate created = cert.getNotBefore().toInstant()
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate();

            // 有效期区间：LoTW 用它界定哪些 QSO 可以用这张证书签
            LocalDate start = created;
            LocalDate end = expires;

            String keyEnc = CryptoUtil.encrypt(
                    Base64.getEncoder().encodeToString(key.getEncoded()), props.getLotw().getSecret());
            String certPem = pemOf(cert);

            LotwCert row = certMapper.selectOne(Wrappers.<LotwCert>lambdaQuery()
                    .eq(LotwCert::getUserId, user.id())
                    .eq(LotwCert::getCallsign, callsign));
            boolean isNew = row == null;
            if (isNew) {
                row = new LotwCert();
                row.setUserId(user.id());
                row.setCallsign(callsign);
            }
            row.setDxcc(dxcc);
            row.setSerial(alias);
            row.setQsoStartDate(start);
            row.setQsoEndDate(end);
            row.setDateCreated(created);
            row.setDateExpires(expires);
            row.setCertPem(certPem);
            row.setKeyPemEnc(keyEnc);
            if (isNew) {
                certMapper.insert(row);
            } else {
                certMapper.updateById(row);
            }

            auditService.log("LOTW_CERT_IMPORT", "lotw_cert", row.getId(),
                    callsign + " 到期 " + expires);
            return certView(row, true);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("解析 p12 证书失败", e);
            throw new BizException(400, "证书解析失败：" + e.getMessage()
                    + "（TQSL 导出的 p12 通常不带密码，若设置过密码请填写）");
        }
    }

    public List<Map<String, Object>> listCertificates(AuthUser user) {
        return certMapper.selectList(Wrappers.<LotwCert>lambdaQuery()
                        .eq(LotwCert::getUserId, user.id())
                        .orderByAsc(LotwCert::getCallsign))
                .stream().map(c -> certView(c, false)).toList();
    }

    @Transactional
    public void deleteCertificate(Long id, AuthUser user) {
        LotwCert c = certMapper.selectById(id);
        if (c == null || !c.getUserId().equals(user.id())) {
            throw BizException.notFound("证书");
        }
        certMapper.deleteById(id);
        auditService.log("LOTW_CERT_DELETE", "lotw_cert", id, c.getCallsign());
    }

    // ================================================================ 上传

    /**
     * 只生成 tQ8 文件而不上传，供用户自行用官方 TQSL 校验或手动提交。
     * 这也是验证签名是否正确的实用手段（TQSL 会拒绝任何格式不对的文件）。
     *
     * <p>一个 tQ8 只签一个证书呼号，所以这里不做多组打包（打包成 zip 用户也没法直接传），
     * 多组时直接拒绝并引导走「上传到 LoTW」的分组上传，避免生成只含一部分记录的文件。</p>
     */
    public byte[] exportTq8(AuthUser user) {
        List<UploadGroup> groups = prepareGroups(user);
        List<UploadGroup> ready = groups.stream().filter(UploadGroup::ready).toList();
        if (ready.isEmpty()) {
            throw new BizException(400, groups.isEmpty() ? "没有待上传的 QSO" : groups.get(0).error());
        }
        if (groups.size() > 1) {
            throw new BizException(400, "存在多个呼号/台站分组，tq8 一次只能装一组；请用「上传到 LoTW」按台站分组上传");
        }
        return ready.get(0).tq8();
    }

    /**
     * 一组按呼号分好、各自签名的待上传数据。
     *
     * @param error 该组无法上传的原因（缺证书 / 证书过期 / 签名失败），{@code null} 表示可以传
     */
    private record UploadGroup(String callsign, LotwCert cert, List<Qso> qsos,
                               byte[] tq8, String filename, String error) {

        boolean ready() {
            return error == null;
        }
    }

    /**
     * 按 QSO 的台站呼号分组准备 tQ8，范围是「当前账号能写的全部日志簿」。
     *
     * <p>LoTW 的同步单位是账号而不是某一本簿：一个人可能有多台、多呼号，
     * 逐本上传既繁琐又容易漏。这里把范围内所有待上传 QSO 合成一批，
     * 按 {@code station_callsign} 分组，每组只用**本呼号**的证书签名。</p>
     *
     * <p>台站元数据取每条 QSO 自己的 {@code station_id}；老数据没写时退到它所在
     * 日志簿的台站。取不到呼号时才退到账号下唯一那张证书的呼号 —— 绝不能借用
     * 别的呼号的证书，否则 LoTW 会把记录签成另一个呼号。</p>
     */
    private List<UploadGroup> prepareGroups(AuthUser user) {
        List<Long> logbookIds = logbookService.writableLogbookIds(user);
        if (logbookIds.isEmpty()) {
            throw new BizException(400, "当前账号还没有可写入的日志簿，无法上传 LoTW");
        }

        // 已拿到 LoTW 确认的记录视为「已上传」——它必然在别处/此前上传过，
        // 再传一次只会重复。confirm_source=LOTW 同理。
        List<Qso> pending = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .in(Qso::getLogbookId, logbookIds)
                .and(w -> w.isNull(Qso::getLotwSent).or().eq(Qso::getLotwSent, "N"))
                .and(w -> w.isNull(Qso::getLotwRcvd).or().ne(Qso::getLotwRcvd, "Y"))
                .and(w -> w.isNull(Qso::getConfirmSource).or().ne(Qso::getConfirmSource, "LOTW"))
                .orderByAsc(Qso::getQsoTimeUtc)
                .last("LIMIT " + props.getLotw().getBatchSize()));
        if (pending.isEmpty()) {
            throw new BizException(400, "没有待上传的 QSO");
        }

        List<LotwCert> certs = certMapper.selectList(Wrappers.<LotwCert>lambdaQuery()
                .eq(LotwCert::getUserId, user.id()));
        String soloCertCall = certs.size() == 1 ? upper(certs.get(0).getCallsign()) : null;

        // 日志簿 → 台站：QSO 自己没写 station_id 的老数据用它兜底
        Map<Long, Long> stationOfLogbook = new HashMap<>();
        List<Logbook> books = logbookMapper.selectBatchIds(
                pending.stream().map(Qso::getLogbookId).filter(Objects::nonNull).distinct().toList());
        for (Logbook lb : books) {
            if (lb.getStationId() != null) {
                stationOfLogbook.put(lb.getId(), lb.getStationId());
            }
        }
        Map<Long, Station> stationCache = new HashMap<>();

        // 分组键 = 呼号 + 台站：同一呼号在两个 QTH 操作时必须分开签名，
        // 否则一组 QSO 会共用第一个台站的网格/州，LoTW 里位置就错了。
        Map<String, List<Qso>> buckets = new LinkedHashMap<>();
        for (Qso q : pending) {
            if (q.getBand() == null || q.getMode() == null || q.getQsoTimeUtc() == null) {
                continue;
            }
            Station qs = stationOf(q, stationOfLogbook, stationCache);
            String call = upper(q.getStationCallsign());
            if (call == null && qs != null) {
                call = upper(qs.getCallsign());
            }
            if (call == null) {
                call = soloCertCall;
            }
            Long stationId = q.getStationId() != null ? q.getStationId()
                    : (qs == null ? null : qs.getId());
            String key = (call == null ? "" : call) + "#" + (stationId == null ? "" : stationId);
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(q);
        }
        if (buckets.isEmpty()) {
            throw new BizException(400, "待上传记录缺少波段/模式/时间，无法生成签名文件");
        }

        List<UploadGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<Qso>> e : buckets.entrySet()) {
            String[] keyParts = e.getKey().split("#", -1);
            String call = keyParts[0];
            List<Qso> qsos = e.getValue();
            Station groupStation = keyParts.length > 1 && !keyParts[1].isBlank()
                    ? stationCache.get(Long.valueOf(keyParts[1])) : null;
            if (groupStation == null) {
                for (Qso q : qsos) {
                    groupStation = stationOf(q, stationOfLogbook, stationCache);
                    if (groupStation != null) {
                        break;
                    }
                }
            }
            String stationLabel = groupStation == null ? "" : "（台站 " + groupStation.getName() + "）";
            if (call.isBlank()) {
                groups.add(new UploadGroup("", null, qsos, null, null,
                        "有 " + qsos.size() + " 条记录缺少台站呼号，且账号下有多张证书，无法判定该用哪张"));
                continue;
            }
            LotwCert cert = pickCertificate(call, user);
            if (cert == null) {
                groups.add(new UploadGroup(call, null, qsos, null, null,
                        "未找到呼号 " + call + " 的 LoTW 证书，请先在「LoTW 同步」中导入 .p12"));
                continue;
            }
            if (cert.getDateExpires() != null && cert.getDateExpires().isBefore(LocalDate.now())) {
                groups.add(new UploadGroup(call, cert, qsos, null, null,
                        "呼号 " + call + " 的证书已于 " + cert.getDateExpires() + " 过期，请重新导入"));
                continue;
            }

            // 签名用的网格/分区取这一组 QSO 实际所在的台站；一条都取不到就无法签名
            if (groupStation == null) {
                groups.add(new UploadGroup(call, cert, qsos, null, null,
                        "呼号 " + call + " 的记录找不到台站，无法读取网格/分区"));
                continue;
            }
            // 中国（DXCC 318）：TQSL 台站记录要 CN_PROVINCE 代码 + 该省允许的 CQ/ITU；
            // 旧台站可能留着错误或空的 zone，在上传时按 TQSL config.xml 的 zonemap 纠正，不改数据库。
            Integer cqZone = groupStation.getCqZone();
            Integer ituZone = groupStation.getItuZone();
            if (Integer.valueOf(318).equals(cert.getDxcc())) {
                String province = groupStation.getState();
                if (province == null || province.isBlank()) {
                    province = xyz.mlxkj.gbqlog.util.ChinaProvinces.of(cert.getCallsign());
                }
                var zone = xyz.mlxkj.gbqlog.util.ChinaProvinces.chooseZone(province, ituZone, cqZone);
                if (zone != null) {
                    ituZone = zone.itu();
                    cqZone = zone.cq();
                }
            }
            LotwSigner.StationInfo info = new LotwSigner.StationInfo(
                    cert.getCallsign(), cert.getDxcc(), groupStation.getGrid(),
                    ituZone, cqZone, groupStation.getIota(),
                    groupStation.getState(), null);
            List<LotwSigner.Contact> contacts = new ArrayList<>();
            for (Qso q : qsos) {
                contacts.add(new LotwSigner.Contact(
                        q.getCallsign(), q.getBand(), null, q.getMode(), q.getSubmode(),
                        q.getPropMode(), q.getSatName(), q.getFreqMhz(), q.getFreqRxMhz(), q.getQsoTimeUtc()));
            }
            try {
                byte[] tq8 = LotwSigner.buildTq8(cert.getCertPem(), privateKeyOf(cert), info, contacts);
                groups.add(new UploadGroup(call, cert, qsos, tq8, tq8Filename(cert), null));
            } catch (Exception ex) {
                log.warn("呼号 {} 生成 LoTW 签名文件失败", call, ex);
                groups.add(new UploadGroup(call, cert, qsos, null, null,
                        "生成签名文件失败：" + ex.getMessage()));
            }
        }
        return groups;
    }

    /** QSO 实际使用的台站：先看自己的 {@code station_id}，老数据没写时退到所在日志簿的台站。 */
    private Station stationOf(Qso q, Map<Long, Long> stationOfLogbook, Map<Long, Station> cache) {
        Long id = q.getStationId();
        if (id == null) {
            id = stationOfLogbook.get(q.getLogbookId());
        }
        return id == null ? null : cache.computeIfAbsent(id, stationMapper::selectById);
    }

    private static String tq8Filename(LotwCert cert) {
        return cert.getCallsign().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                + "-" + Times.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss"))
                + "-gbqlog.tq8";
    }

    /**
     * 上传当前账号（全部可写日志簿）里尚未上传的 QSO，按呼号分组各自签名、各自 POST。
     *
     * <p>只挑 {@code lotw_sent} 为空或 {@code N} 的记录；某组全部被 LoTW 接受才回写该组
     * {@code Y} 与上传时间，所以重复点击不会重复上传同一批数据。</p>
     *
     * <p><b>刻意不加 {@code @Transactional}</b>：HTTP 往返可能几十秒，包在事务里会一直占着
     * 数据库连接；回写只用 {@link TransactionTemplate} 开一个短事务。</p>
     */
    public Map<String, Object> upload(AuthUser user) {
        log.info("LoTW 上传开始：user={}，批量上限={}", user.id(), props.getLotw().getBatchSize());
        List<UploadGroup> groups = prepareGroups(user);

        List<Map<String, Object>> groupViews = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int total = 0;
        String singleFile = null;
        for (UploadGroup g : groups) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("callsign", g.callsign());
            row.put("count", g.qsos().size());
            int uploaded = 0;
            String message;
            if (!g.ready()) {
                message = g.error();
            } else {
                try {
                    String boundary = "----GBQlogBoundary" + System.currentTimeMillis();
                    byte[] body = multipart(boundary, "upfile", g.filename(), g.tq8());
                    HttpRequest req = HttpRequest.newBuilder(URI.create(props.getLotw().getUploadUrl()))
                            .timeout(Duration.ofSeconds(240))
                            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                            .build();
                    HttpResponse<String> resp = http.send(req,
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                    String text = resp.body() == null ? "" : resp.body();
                    // ARRL 成功时会返回 <!-- .UPL. accepted --> 注释
                    if (!text.contains(".UPL. accepted")) {
                        message = "LoTW 未接受本次上传：" + summarize(text, resp.statusCode());
                        updateCertStatus(g.cert(), "FAILED", truncate(text, 480), null);
                    } else {
                        LocalDateTime now = Times.now();
                        markSent(g.qsos(), now);
                        updateCertStatus(g.cert(), "SUCCESS", g.filename(), now);
                        uploaded = g.qsos().size();
                        total += uploaded;
                        singleFile = g.filename();
                        message = "已上传 " + uploaded + " 条";
                    }
                } catch (Exception e) {
                    log.warn("呼号 {} 上传 LoTW 失败", g.callsign(), e);
                    updateCertStatus(g.cert(), "FAILED", truncate(e.getMessage(), 480), null);
                    message = "上传失败：" + e.getMessage();
                }
            }
            if (uploaded == 0) {
                failed.add(g.callsign().isBlank() ? "未知呼号" : g.callsign());
            }
            row.put("uploaded", uploaded);
            row.put("message", message);
            groupViews.add(row);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("groups", groupViews);
        result.put("uploaded", total);
        if (groups.size() == 1 && singleFile != null) {
            result.put("filename", singleFile);
        }
        String message = total > 0 ? "已上传 " + total + " 条通联" : "本次没有记录被 LoTW 接受";
        if (!failed.isEmpty()) {
            message = message + "；有 " + failed.size() + " 组未成功：" + String.join("、", failed);
        }
        result.put("message", message);
        saveRun(user, "UPLOAD", total, message);
        log.info("LoTW 上传完成：user={}，分组={}，结果={}", user.id(), groups.size(), message);
        auditService.log("LOTW_UPLOAD", "lotw", null, message);
        return result;
    }

    /**
     * 组内全部被接受后一次性回写 {@code lotw_sent}。
     *
     * <p>一条 UPDATE 覆盖整组，既快又避免「写了一半」的中间状态；
     * 事务由 {@link TransactionTemplate} 现场开启，不依赖调用方。</p>
     */
    private void markSent(List<Qso> qsos, LocalDateTime now) {
        List<Long> ids = qsos.stream().map(Qso::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> qsoMapper.update(null, Wrappers.<Qso>lambdaUpdate()
                .in(Qso::getId, ids)
                .set(Qso::getLotwSent, "Y")
                .set(Qso::getLotwSentAt, now)));
    }

    /** 证书上的「最近一次上传」状态；写失败只记日志，不影响本次上传结果。 */
    private void updateCertStatus(LotwCert cert, String status, String message, LocalDateTime at) {
        if (cert == null) {
            return;
        }
        try {
            cert.setLastUploadStatus(status);
            cert.setLastUploadMessage(message);
            if (at != null) {
                cert.setLastUpload(at);
            }
            certMapper.updateById(cert);
        } catch (Exception e) {
            log.warn("回写 LoTW 证书状态失败（呼号 {}）：{}", cert.getCallsign(), e.toString());
        }
    }

    // ================================================================ 下载

    /** 保存 LoTW 网站账号（下载确认结果用）。密码加密存储。 */
    @Transactional
    public void saveAccount(String login, String password, AuthUser user) {
        if (login == null || login.isBlank()) {
            throw new BizException(400, "请填写 LoTW 用户名");
        }
        LotwAccount acc = accountMapper.selectOne(Wrappers.<LotwAccount>lambdaQuery()
                .eq(LotwAccount::getUserId, user.id()));
        boolean isNew = acc == null;
        if (isNew) {
            acc = new LotwAccount();
            acc.setUserId(user.id());
        }
        acc.setLotwLogin(login.trim());
        if (password != null && !password.isBlank()) {
            acc.setLotwPasswordEnc(CryptoUtil.encrypt(password, props.getLotw().getSecret()));
        }
        if (isNew) {
            accountMapper.insert(acc);
        } else {
            accountMapper.updateById(acc);
        }
        auditService.log("LOTW_ACCOUNT_SAVE", "lotw_account", acc.getId(), login.trim());
    }

    public Map<String, Object> accountView(AuthUser user) {
        LotwAccount acc = accountMapper.selectOne(Wrappers.<LotwAccount>lambdaQuery()
                .eq(LotwAccount::getUserId, user.id()));
        Map<String, Object> m = new LinkedHashMap<>();
        if (acc == null) {
            m.put("configured", false);
            return m;
        }
        m.put("configured", acc.getLotwPasswordEnc() != null && !acc.getLotwPasswordEnc().isBlank());
        m.put("login", acc.getLotwLogin());
        m.put("lastDownload", acc.getLastDownload());
        m.put("lastDownloadStatus", acc.getLastDownloadStatus());
        m.put("autoUploadEnabled", Boolean.TRUE.equals(acc.getAutoUploadEnabled()));
        m.put("autoUploadIntervalHours", acc.getAutoUploadIntervalHours() == null ? 24 : acc.getAutoUploadIntervalHours());
        m.put("lastAutoUploadAt", acc.getLastAutoUploadAt());
        m.put("lastAutoUploadStatus", acc.getLastAutoUploadStatus());
        m.put("autoDownloadEnabled", Boolean.TRUE.equals(acc.getAutoDownloadEnabled()));
        m.put("autoDownloadIntervalHours", acc.getAutoDownloadIntervalHours() == null ? 24 : acc.getAutoDownloadIntervalHours());
        m.put("lastAutoDownloadAt", acc.getLastAutoDownloadAt());
        m.put("lastAutoDownloadStatus", acc.getLastAutoDownloadStatus());
        return m;
    }

    /** 保存自动上传配置；没有账号记录时同时建一条，便于先开自动上传再补登录信息。 */
    @Transactional
    public void saveAutoUpload(Boolean enabled, Integer intervalHours,
                               Boolean downloadEnabled, Integer downloadIntervalHours, AuthUser user) {
        LotwAccount acc = accountMapper.selectOne(Wrappers.<LotwAccount>lambdaQuery()
                .eq(LotwAccount::getUserId, user.id()));
        boolean created = false;
        if (acc == null) {
            acc = new LotwAccount();
            acc.setUserId(user.id());
            created = true;
        }
        acc.setAutoUploadEnabled(Boolean.TRUE.equals(enabled));
        acc.setAutoUploadIntervalHours(intervalHours == null ? 24 : Math.min(Math.max(intervalHours, 1), 24 * 30));
        acc.setAutoDownloadEnabled(Boolean.TRUE.equals(downloadEnabled));
        acc.setAutoDownloadIntervalHours(downloadIntervalHours == null ? 24
                : Math.min(Math.max(downloadIntervalHours, 1), 24 * 30));
        if (created) {
            accountMapper.insert(acc);
        } else {
            accountMapper.updateById(acc);
        }
        auditService.log("LOTW_AUTO_UPLOAD_SAVE", "lotw_account", acc.getId(),
                "enabled=" + acc.getAutoUploadEnabled() + " interval=" + acc.getAutoUploadIntervalHours() + "h");
    }

    @Transactional
    public void deleteAccount(AuthUser user) {
        accountMapper.delete(Wrappers.<LotwAccount>lambdaQuery().eq(LotwAccount::getUserId, user.id()));
        auditService.log("LOTW_ACCOUNT_DELETE", "lotw_account", null, "清除 LoTW 下载账号");
    }

    /**
     * 下载 LoTW 的确认结果并回写 QSO。
     *
     * <p>使用 {@code lotwreport.adi}：只取「已被对方确认」的记录，按
     * 「对方呼号 + 我方台站呼号 + 波段 + 模式 + UTC 时间」匹配本地 QSO。</p>
     *
     * <p><b>只写 LoTW 确认</b>：命中后只置 {@code lotw_rcvd=Y}、{@code confirmed_at}、
     * {@code confirm_source=LOTW}。<b>绝不碰 {@code qsl_rcvd*}</b> —— LoTW 电子确认与
     * 纸质卡签收是两件独立的事，把前者写成后者会让卡片台账凭空多出「已收到」。</p>
     */
    @Transactional
    public Map<String, Object> download(Integer sinceDays, Boolean fullFromStart, AuthUser user) {
        LotwAccount acc = accountMapper.selectOne(Wrappers.<LotwAccount>lambdaQuery()
                .eq(LotwAccount::getUserId, user.id()));
        if (acc == null || acc.getLotwPasswordEnc() == null) {
            throw new BizException(400, "请先填写 LoTW 下载账号与密码");
        }
        String pwd = CryptoUtil.decrypt(acc.getLotwPasswordEnc(), props.getLotw().getSecret());
        // 增量同步：没显式给天数时，从上一次成功下载的日期往前一天开始（重叠一天防边界漏单）；
        // 第一次下载没有历史，退回最近 30 天。
        boolean all = Boolean.TRUE.equals(fullFromStart);
        LocalDate since;
        if (all) {
            // LoTW 在不带日期时并不保证返回全部历史；显式从 1970-01-01 开始才是真正的全量
            since = LocalDate.of(1970, 1, 1);
        } else if (sinceDays != null && sinceDays > 0) {
            since = LocalDate.now().minusDays(Math.min(sinceDays, 3650));
        } else if (acc.getLastDownload() != null) {
            since = acc.getLastDownload().toLocalDate().minusDays(1);
        } else {
            since = LocalDate.now().minusDays(30);
        }

        String url = props.getLotw().getDownloadUrl()
                + "?login=" + enc(acc.getLotwLogin())
                + "&password=" + enc(pwd)
                + "&qso_query=1&qso_qsl=yes&qso_qsldetail=yes&qso_mydetail=yes"
                + "&qso_qslsince=" + since.format(DateTimeFormatter.ISO_DATE);

        Map<String, Object> result = new LinkedHashMap<>();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(240))
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String text = resp.body() == null ? "" : resp.body();

            String head = text.length() > 6000 ? text.substring(0, 6000) : text;
            if (head.contains("Username/password incorrect")) {
                throw new BizException(400, "LoTW 用户名或密码不正确");
            }
            if (head.contains("Page Request Limit")) {
                throw new BizException(429, "LoTW 下载请求过于频繁，请稍后再试");
            }
            if (!text.startsWith("ARRL Logbook of the World Status Report")) {
                throw new BizException(400, "LoTW 返回内容异常（HTTP " + resp.statusCode() + "）");
            }

            List<Map<String, String>> rows = AdifParser.parse(text);
            int matched = 0;
            int scanned = 0;
            LocalDateTime now = Times.now();
            for (Map<String, String> r : rows) {
                // 只处理对方已确认的记录
                if (!"Y".equalsIgnoreCase(r.getOrDefault("QSL_RCVD", ""))) {
                    continue;
                }
                scanned++;
                Qso q = matchQso(r, user);
                if (q == null) {
                    // 可能只是报告里的我方呼号带 /5、本地台站没写后缀：
                    // 忽略 STATION_CALLSIGN 再找一次，找到就挂起供用户更换台站
                    Qso fallback = matchQsoWithoutStation(r, user);
                    if (fallback != null) {
                        saveMismatch(fallback, r, user);
                    }
                    continue;
                }
                boolean changed = false;
                if (!"Y".equals(q.getLotwRcvd())) {
                    q.setLotwRcvd("Y");
                    changed = true;
                }
                if (!"LOTW".equalsIgnoreCase(q.getConfirmSource())) {
                    q.setConfirmSource("LOTW");
                    changed = true;
                }
                if (q.getConfirmedAt() == null) {
                    // 报告里的 QSLRDATE 是对方确认的日期；没有就按本次下载时间记
                    LocalDate qslDate = parseQslDate(r.get("QSLRDATE"), null);
                    q.setConfirmedAt(qslDate == null ? now : qslDate.atStartOfDay());
                    changed = true;
                }
                // LoTW 报告里带来的字段：本地为空才补，已有值一律保留
                changed |= fillFromLotwReport(q, r);
                // 卡片签收（qsl_rcvd / qsl_rcvd_date / qsl_rcvd_via）属于纸质卡台账，这里一概不写
                if (changed) {
                    qsoMapper.updateById(q);
                    matched++;
                }
            }

            acc.setLastDownload(now);
            acc.setLastDownloadStatus("成功：命中 " + matched + " 条（扫描 " + scanned + " 条）");
            accountMapper.updateById(acc);

            result.put("scanned", scanned);
            result.put("matched", matched);
            result.put("since", all ? "ALL" : since.toString());
            result.put("message", (all ? "从头" : "从 " + since) + " 共 " + scanned
                    + " 条确认记录，回写 " + matched
                    + " 条（只写 LoTW 确认，不改变纸质卡状态）");
            saveRun(user, "DOWNLOAD", matched, result.get("message").toString());
            auditService.log("LOTW_DOWNLOAD", "lotw_account", acc.getId(), result.get("message").toString());
            return result;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("LoTW 下载失败", e);
            // 失败不能推进增量游标，否则失败期间的新确认会被永久跳过。
            acc.setLastDownloadStatus("失败：" + e.getMessage());
            accountMapper.updateById(acc);
            throw new BizException(400, "下载失败：" + e.getMessage());
        }
    }

    /**
     * 同步状态：待上传 / 已上传 / 已确认，口径是<b>整个账号</b>。
     *
     * <p>LoTW 的上传与下载本来就以账号为单位，状态再按某一本簿统计，
     * 就会出现「簿里显示 0 待传、上传却传了一批」的矛盾。范围内可写簿为空时
     * 三个计数都是 0，不报错。</p>
     */
    public Map<String, Object> status(AuthUser user) {
        List<Long> logbookIds = logbookService.writableLogbookIds(user);
        long pending = 0;
        long sent = 0;
        long rcvd = 0;
        if (!logbookIds.isEmpty()) {
            pending = qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                    .in(Qso::getLogbookId, logbookIds)
                    .and(w -> w.isNull(Qso::getLotwSent).or().eq(Qso::getLotwSent, "N"))
                    .and(w -> w.isNull(Qso::getLotwRcvd).or().ne(Qso::getLotwRcvd, "Y"))
                    .and(w -> w.isNull(Qso::getConfirmSource).or().ne(Qso::getConfirmSource, "LOTW")));
            sent = qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                    .in(Qso::getLogbookId, logbookIds).eq(Qso::getLotwSent, "Y"));
            rcvd = qsoMapper.selectCount(Wrappers.<Qso>lambdaQuery()
                    .in(Qso::getLogbookId, logbookIds).eq(Qso::getLotwRcvd, "Y"));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pending", pending);
        m.put("sent", sent);
        m.put("confirmed", rcvd);
        m.put("certificates", listCertificates(user));
        m.put("account", accountView(user));
        return m;
    }

    // ================================================================ 内部

    private Qso matchQso(Map<String, String> r, AuthUser user) {
        String call = upper(r.get("CALL"));
        // 我方呼号：报告里有 STATION_CALLSIGN 就要求与 QSO 上的台站呼号一致，
        // 否则同一对方呼号、同一时刻的另一本日志簿会被误命中
        String myCall = upper(r.get("STATION_CALLSIGN"));
        String band = r.get("BAND") == null ? null : r.get("BAND").trim().toLowerCase(Locale.ROOT);
        String mode = upper(r.get("MODE"));
        String date = r.get("QSO_DATE");
        String time = r.get("TIME_ON");
        if (call == null || date == null || time == null) {
            return null;
        }
        LocalDateTime at;
        try {
            at = LocalDateTime.parse(date + pad(time), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        } catch (DateTimeParseException e) {
            return null;
        }
        // 全匹配：对方呼号 + 我方台站呼号 + 波段 + 模式 + 通联时间（精确到秒）都要对上。
        // 不用 ±60s 容差，避免把同一分钟内的两条不同记录串到一起。
        var w = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getCallsign, call)
                .eq(Qso::getQsoTimeUtc, at);
        if (band != null && !band.isBlank()) {
            w.eq(Qso::getBand, band);
        }
        if (mode != null && !mode.isBlank()) {
            w.eq(Qso::getMode, mode);
        }
        if (myCall != null) {
            // 全匹配：报告里带了我方呼号，QSO 上的台站呼号必须完全相同（/5 不会被主呼号命中）
            w.eq(Qso::getStationCallsign, myCall);
        }
        if (!user.isAdmin()) {
            // 只能在本人参与的日志簿里找
            w.inSql(Qso::getLogbookId,
                    "SELECT logbook_id FROM logbook_operator WHERE user_id = " + user.id());
            // 再加一层归属校验：别人记在你日志簿里的 QSO 不该被你的 LoTW 报告顶掉
            // （历史导入的 operator_user_id 可能为空，这类行不参与归属判断）
            w.and(x -> x.eq(Qso::getOperatorUserId, user.id()).or().isNull(Qso::getOperatorUserId));
        }
        List<Qso> hits = qsoMapper.selectList(w.last("LIMIT 1"));
        return hits.isEmpty() ? null : hits.get(0);
    }

    /** 不比较我方呼号，仅按对方呼号/波段/模式/时间定位，用于识别台站后缀不一致。 */
    private Qso matchQsoWithoutStation(Map<String, String> r, AuthUser user) {
        String call = upper(r.get("CALL"));
        String band = r.get("BAND") == null ? null : r.get("BAND").trim().toLowerCase(Locale.ROOT);
        String mode = upper(r.get("MODE"));
        String date = r.get("QSO_DATE");
        String time = r.get("TIME_ON");
        if (call == null || date == null || time == null) {
            return null;
        }
        LocalDateTime at;
        try {
            at = LocalDateTime.parse(date + pad(time), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        } catch (DateTimeParseException e) {
            return null;
        }
        var w = Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getCallsign, call)
                .eq(Qso::getQsoTimeUtc, at);
        if (band != null && !band.isBlank()) w.eq(Qso::getBand, band);
        if (mode != null && !mode.isBlank()) w.eq(Qso::getMode, mode);
        if (!user.isAdmin()) {
            w.inSql(Qso::getLogbookId,
                    "SELECT logbook_id FROM logbook_operator WHERE user_id = " + user.id());
            w.and(x -> x.eq(Qso::getOperatorUserId, user.id()).or().isNull(Qso::getOperatorUserId));
        }
        List<Qso> hits = qsoMapper.selectList(w.last("LIMIT 1"));
        return hits.isEmpty() ? null : hits.get(0);
    }

    private void saveMismatch(Qso q, Map<String, String> r, AuthUser user) {
        String reportCall = upper(r.get("STATION_CALLSIGN"));
        LotwStationMismatch old = mismatchMapper.selectOne(Wrappers.<LotwStationMismatch>lambdaQuery()
                .eq(LotwStationMismatch::getQsoId, q.getId())
                .eq(LotwStationMismatch::getReportStationCall, reportCall)
                .last("LIMIT 1"));
        if (old != null) {
            return;
        }
        LotwStationMismatch m = new LotwStationMismatch();
        m.setUserId(user.id());
        m.setQsoId(q.getId());
        m.setReportStationCall(reportCall);
        m.setCurrentStationCall(q.getStationCallsign());
        m.setReportCall(q.getCallsign());
        m.setBand(q.getBand());
        m.setMode(q.getMode());
        m.setQsoTimeUtc(q.getQsoTimeUtc());
        m.setQslDate(parseQslDate(r.get("QSLRDATE"), null));
        m.setGrid(upper(r.get("GRIDSQUARE")));
        m.setCreatedAt(Times.now());
        try {
            mismatchMapper.insert(m);
        } catch (Exception ignore) {
            // 并发下载重复插入时忽略
        }
    }

    /** 待处理：LoTW 报告的我方呼号与本地台站不一致。 */
    public List<Map<String, Object>> mismatches(AuthUser user) {
        List<LotwStationMismatch> rows = mismatchMapper.selectList(
                Wrappers.<LotwStationMismatch>lambdaQuery()
                        .eq(!user.isAdmin(), LotwStationMismatch::getUserId, user.id())
                        .orderByDesc(LotwStationMismatch::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (LotwStationMismatch m : rows) {
            Qso q = m.getQsoId() == null ? null : qsoMapper.selectById(m.getQsoId());
            if (q == null) continue;
            Logbook lb = logbookMapper.selectById(q.getLogbookId());
            Station cur = q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
            String myGrid = upper(q.getMyGrid());
            List<Map<String, Object>> candidates = candidates(lb, myGrid);
            List<Long> recommended = candidates.stream()
                    .filter(c -> Boolean.TRUE.equals(c.get("gridMatch")))
                    .map(c -> ((Number) c.get("id")).longValue()).toList();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", m.getId());
            row.put("qsoId", m.getQsoId());
            row.put("myGrid", myGrid);
            row.put("currentStationId", q.getStationId());
            row.put("currentStationName", cur == null ? null : cur.getName());
            row.put("currentStationCall", q.getStationCallsign() == null ? m.getCurrentStationCall() : q.getStationCallsign());
            row.put("reportStationCall", m.getReportStationCall());
            row.put("reportCall", m.getReportCall());
            row.put("band", m.getBand());
            row.put("mode", m.getMode());
            row.put("qsoTimeUtc", m.getQsoTimeUtc());
            row.put("grid", m.getGrid());
            row.put("gridCheck", gridCheck(myGrid, cur == null ? null : cur.getGrid()));
            row.put("candidates", candidates);
            row.put("recommendedStationId", recommended.size() == 1 ? recommended.get(0) : null);
            row.put("recommendedStationIds", recommended);
            out.add(row);
        }
        return out;
    }

    /** 逐条修正台站；旧 ids+stationId 请求必须显式 confirmLegacy=true。 */
    @Transactional
    public Map<String, Object> fixMismatches(LotwFixDtos.MismatchFixRequest req, AuthUser user) {
        List<LotwFixDtos.FixItem> items = new ArrayList<>();
        if (req != null && req.items() != null && !req.items().isEmpty()) {
            items.addAll(req.items());
        } else if (req != null && req.ids() != null && req.stationId() != null) {
            if (!Boolean.TRUE.equals(req.confirmLegacy())) {
                throw new BizException(400,
                        "旧批量请求会把所选 " + req.ids().size()
                                + " 条 QSO 全部设为同一台站，存在串台风险；请改用 items 逐条指定，或确认后传 confirmLegacy=true");
            }
            for (Long id : req.ids()) {
                items.add(new LotwFixDtos.FixItem(id, null, req.stationId(), "LEGACY_BATCH", true));
            }
        }
        if (items.isEmpty()) throw new BizException(400, "没有要处理的台站不符记录");

        List<Map<String, Object>> done = new ArrayList<>();
        int gridMismatches = 0;
        for (LotwFixDtos.FixItem item : items) {
            if (item.id() == null) throw new BizException(400, "每条修正必须带台站不符记录 id");
            if (item.stationId() == null) throw new BizException(400, "每条修正必须选择目标台站");
            LotwStationMismatch m = mismatchMapper.selectById(item.id());
            if (m == null) continue;
            if (!user.isAdmin() && !user.id().equals(m.getUserId())) {
                throw BizException.forbidden("只能处理自己的台站不符记录");
            }
            Qso q = qsoMapper.selectById(m.getQsoId());
            if (q == null) {
                mismatchMapper.deleteById(item.id());
                continue;
            }
            GridFix fix = applyStationFix(q, item.stationId(), user, m.getReportStationCall(),
                    m.getReportCall(), m.getQslDate(), m.getGrid(), item.basis(), "LOTW_REPORT",
                    item.gridMismatchAck());
            if (fix.gridMismatch()) gridMismatches++;
            mismatchMapper.deleteById(item.id());
            done.add(fix.row());
        }
        auditService.log("LOTW_STATION_FIX", "lotw", null,
                "逐条处理台站不符 " + done.size() + " 条，网格不一致 " + gridMismatches + " 条");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fixed", done.size());
        out.put("gridMismatch", gridMismatches);
        out.put("items", done);
        return out;
    }

    /** 管理员台站一致性检查：my_grid 与当前台站 grid 前缀不一致的 QSO。 */
    public List<Map<String, Object>> stationConsistency(AuthUser user) {
        requireAdmin(user);
        List<Qso> qsos = qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                .eq(Qso::getDeleted, false)
                .isNotNull(Qso::getMyGrid).ne(Qso::getMyGrid, "")
                .orderByDesc(Qso::getQsoTimeUtc));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Qso q : qsos) {
            Station st = q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
            String myGrid = upper(q.getMyGrid());
            String stationGrid = st == null ? null : upper(st.getGrid());
            if (st != null && gridCompatible(myGrid, stationGrid)) continue;
            Logbook lb = logbookMapper.selectById(q.getLogbookId());
            List<Map<String, Object>> candidates = candidates(lb, myGrid);
            List<Long> recommended = candidates.stream()
                    .filter(c -> Boolean.TRUE.equals(c.get("gridMatch")))
                    .map(c -> ((Number) c.get("id")).longValue()).toList();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("qsoId", q.getId());
            row.put("logbookId", q.getLogbookId());
            row.put("logbookName", lb == null ? null : lb.getName());
            row.put("callsign", q.getCallsign());
            row.put("myGrid", myGrid);
            row.put("stationId", q.getStationId());
            row.put("stationName", st == null ? null : st.getName());
            row.put("stationCallsign", q.getStationCallsign());
            row.put("stationGrid", stationGrid);
            row.put("band", q.getBand());
            row.put("mode", q.getMode());
            row.put("qsoTimeUtc", q.getQsoTimeUtc());
            row.put("gridCheck", st == null ? "NO_STATION" : gridCheck(myGrid, stationGrid));
            row.put("candidates", candidates);
            row.put("recommendedStationId", recommended.size() == 1 ? recommended.get(0) : null);
            row.put("recommendedStationIds", recommended);
            out.add(row);
        }
        return out;
    }

    public byte[] exportStationConsistency(AuthUser user) {
        List<Map<String, Object>> rows = stationConsistency(user);
        StringBuilder sb = new StringBuilder("\uFEFF");
        try (org.apache.commons.csv.CSVPrinter printer = new org.apache.commons.csv.CSVPrinter(sb,
                org.apache.commons.csv.CSVFormat.DEFAULT.builder()
                        .setHeader("QSO_ID", "LOG_BOOK", "CALL", "MY_GRID", "STATION_ID",
                                "STATION_NAME", "STATION_CALL", "STATION_GRID", "BAND", "MODE",
                                "QSO_TIME_UTC", "CHECK").build())) {
            for (Map<String, Object> r : rows) {
                printer.printRecord(r.get("qsoId"), r.get("logbookName"), r.get("callsign"),
                        r.get("myGrid"), r.get("stationId"), r.get("stationName"),
                        r.get("stationCallsign"), r.get("stationGrid"), r.get("band"),
                        r.get("mode"), r.get("qsoTimeUtc"), r.get("gridCheck"));
            }
        } catch (Exception e) {
            throw new BizException(500, "一致性检查导出失败");
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 一致性检查页逐条改台站：同样校验呼号/网格并逐条审计。 */
    @Transactional
    public Map<String, Object> fixStationConsistency(LotwFixDtos.ConsistencyFixRequest req, AuthUser user) {
        requireAdmin(user);
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new BizException(400, "没有要处理的一致性记录");
        }
        List<Map<String, Object>> done = new ArrayList<>();
        int gridMismatches = 0;
        for (LotwFixDtos.FixItem item : req.items()) {
            if (item.qsoId() == null || item.stationId() == null) {
                throw new BizException(400, "每条修正必须包含 qsoId 和 stationId");
            }
            Qso q = qsoMapper.selectById(item.qsoId());
            if (q == null || Boolean.TRUE.equals(q.getDeleted())) {
                throw new BizException(404, "QSO 不存在");
            }
            GridFix fix = applyStationFix(q, item.stationId(), user, null, q.getCallsign(),
                    null, null, item.basis(), "CONSISTENCY_CHECK", item.gridMismatchAck());
            if (fix.gridMismatch()) gridMismatches++;
            done.add(fix.row());
        }
        auditService.log("LOTW_STATION_FIX", "lotw", null,
                "台站一致性检查修正 " + done.size() + " 条，网格仍不一致 " + gridMismatches + " 条");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fixed", done.size());
        out.put("gridMismatch", gridMismatches);
        out.put("items", done);
        return out;
    }

    private record GridFix(boolean gridMismatch, Map<String, Object> row) {
    }

    private GridFix applyStationFix(Qso q, Long stationId, AuthUser user, String reportStationCall,
                                    String reportCall, LocalDate qslDate, String reportGrid,
                                    String basis, String source, Boolean ack) {
        Station st = stationMapper.selectById(stationId);
        if (st == null) throw new BizException(404, "目标台站不存在");
        if (Boolean.TRUE.equals(st.getArchived())) {
            throw new BizException(400, "目标台站 " + st.getName() + " 已折叠，请先解除折叠");
        }
        Logbook lb = logbookMapper.selectById(q.getLogbookId());
        if (lb == null || lb.getCallsign() == null || st.getBaseCallsign() == null
                || !lb.getCallsign().equalsIgnoreCase(st.getBaseCallsign())) {
            throw new BizException(400, "台站 " + st.getName() + " 不属于呼号 "
                    + (lb == null ? "?" : lb.getCallsign()) + " 的日志簿");
        }
        String myGrid = upper(q.getMyGrid());
        String stationGrid = upper(st.getGrid());
        String check = gridCheck(myGrid, stationGrid);
        boolean mismatch = "MISMATCH".equals(check);
        if (mismatch && !Boolean.TRUE.equals(ack)) {
            // 前端必须二次确认；API 直接调用时也强制要求确认，避免再出现整批错配。
            throw new BizException(400, "网格不一致确认缺失：my_grid=" + myGrid
                    + "，台站 " + st.getName() + " 的 grid=" + stationGrid
                    + "；请确认后传 gridMismatchAck=true");
        }
        Long oldStationId = q.getStationId();
        String oldCall = q.getStationCallsign();
        String oldName = null;
        if (oldStationId != null) {
            Station old = stationMapper.selectById(oldStationId);
            oldName = old == null ? null : old.getName();
        }
        q.setStationId(st.getId());
        q.setStationCallsign(st.getCallsign());
        q.setOperatorCallsign(st.getCallsign());
        q.setMyGrid(stationGrid);
        q.setMyLat(st.getLatitude());
        q.setMyLon(st.getLongitude());
        q.setLotwRcvd("Y");
        q.setConfirmSource("LOTW");
        if (q.getConfirmedAt() == null) {
            q.setConfirmedAt(qslDate == null ? Times.now() : qslDate.atStartOfDay());
        }
        if ((q.getGrid() == null || q.getGrid().isBlank()) && reportGrid != null) {
            q.setGrid(reportGrid);
        }
        qsoMapper.updateById(q);

        String detail = "来源=" + source
                + "；qsoId=" + q.getId()
                + "；报告台站呼号=" + (reportStationCall == null ? "-" : reportStationCall)
                + "；对方呼号=" + (reportCall == null ? q.getCallsign() : reportCall)
                + "；原台站=" + oldStationId + "/" + oldCall + (oldName == null ? "" : "（" + oldName + "）")
                + "；新台站=" + st.getId() + "/" + st.getCallsign() + "（" + st.getName() + "）"
                + "；myGrid=" + (myGrid == null ? "-" : myGrid)
                + "；stationGrid=" + (stationGrid == null ? "-" : stationGrid)
                + "；gridCheck=" + check
                + "；网格不一致=" + mismatch
                + "；已确认=" + Boolean.TRUE.equals(ack)
                + "；依据=" + (basis == null || basis.isBlank() ? "MANUAL" : basis.toUpperCase(Locale.ROOT))
                + "；QSO时间=" + q.getQsoTimeUtc();
        auditService.log("LOTW_STATION_FIX", "qso", q.getId(), detail);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("qsoId", q.getId());
        row.put("oldStationId", oldStationId);
        row.put("oldStationCall", oldCall);
        row.put("oldStationName", oldName);
        row.put("newStationId", st.getId());
        row.put("newStationCall", st.getCallsign());
        row.put("newStationName", st.getName());
        row.put("myGrid", myGrid);
        row.put("stationGrid", stationGrid);
        row.put("gridCheck", check);
        row.put("gridMismatch", mismatch);
        row.put("basis", basis == null || basis.isBlank() ? "MANUAL" : basis.toUpperCase(Locale.ROOT));
        return new GridFix(mismatch, row);
    }

    private void requireAdmin(AuthUser user) {
        if (user == null || !user.isAdmin()) {
            throw BizException.forbidden("仅系统管理员可执行台站一致性检查");
        }
    }

    private List<Map<String, Object>> candidates(Logbook lb, String myGrid) {
        if (lb == null || lb.getCallsign() == null) return List.of();
        List<Station> list = stationMapper.selectList(Wrappers.<Station>lambdaQuery()
                .eq(Station::getBaseCallsign, lb.getCallsign())
                .and(w -> w.isNull(Station::getArchived).or().eq(Station::getArchived, false))
                .orderByAsc(Station::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Station st : list) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", st.getId());
            c.put("name", st.getName());
            c.put("callsign", st.getCallsign());
            c.put("grid", upper(st.getGrid()));
            c.put("gridMatch", gridCompatible(myGrid, st.getGrid()));
            out.add(c);
        }
        return out;
    }

    private static String gridCheck(String myGrid, String stationGrid) {
        if (myGrid == null || myGrid.isBlank()) return "NO_MY_GRID";
        if (stationGrid == null || stationGrid.isBlank()) return "NO_STATION_GRID";
        return gridCompatible(myGrid, stationGrid) ? "MATCH" : "MISMATCH";
    }

    private static boolean gridCompatible(String a, String b) {
        String x = upper(a);
        String y = upper(b);
        if (x == null || y == null) return false;
        return x.startsWith(y) || y.startsWith(x);
    }

    private static String upper(String v) {
        return v == null || v.isBlank() ? null : v.trim().toUpperCase(Locale.ROOT);
    }

    private void saveRun(AuthUser user, String type, int count, String message) {
        try {
            LotwRunLog run = new LotwRunLog();
            run.setUserId(user.id());
            run.setRunType(type);
            run.setStatus("SUCCESS");
            run.setItemCount(count);
            run.setMessage(message != null && message.length() > 480 ? message.substring(0, 480) : message);
            run.setStartedAt(Times.now());
            run.setFinishedAt(Times.now());
            runLogMapper.insert(run);
        } catch (Exception e) {
            log.warn("写 LoTW 运行日志失败：{}", e.getMessage());
        }
    }

    /** LoTW 上传/下载运行记录（分页）。 */
    public PageResult<Map<String, Object>> runs(AuthUser user, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        long total = runLogMapper.selectCount(Wrappers.<LotwRunLog>lambdaQuery()
                .eq(!user.isAdmin(), LotwRunLog::getUserId, user.id()));
        List<LotwRunLog> rows = runLogMapper.selectList(Wrappers.<LotwRunLog>lambdaQuery()
                .eq(!user.isAdmin(), LotwRunLog::getUserId, user.id())
                .orderByDesc(LotwRunLog::getId).last("LIMIT " + s + " OFFSET " + ((p - 1) * s)));
        List<Map<String, Object>> out = new ArrayList<>();
        for (LotwRunLog r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("runType", r.getRunType());
            m.put("status", r.getStatus());
            m.put("itemCount", r.getItemCount());
            m.put("message", r.getMessage());
            m.put("finishedAt", r.getFinishedAt());
            out.add(m);
        }
        return PageResult.of(out, total, p, s);
    }

    private LotwCert pickCertificate(String stationCallsign, AuthUser user) {
        String call = upper(stationCallsign);
        if (call == null) {
            return null;
        }
        // 先精确匹配：有 CALL/5 的证书就用它。
        LotwCert exact = certMapper.selectOne(Wrappers.<LotwCert>lambdaQuery()
                .eq(LotwCert::getUserId, user.id()).eq(LotwCert::getCallsign, call).last("LIMIT 1"));
        if (exact != null) {
            return exact;
        }
        // 没有 /5、/6、/P 专用证书时，退回本体呼号证书签名。
        // 签名用本体证书，但 tQ8 里的 STATION_CALLSIGN 仍是完整呼号（含前后缀），
        // 这样常见的便携/分区操作不需要为每个后缀单独申请证书；失败时仍按组报错。
        String base = xyz.mlxkj.gbqlog.util.Texts.baseCallsign(call);
        if (base != null && !base.equals(call)) {
            LotwCert baseCert = certMapper.selectOne(Wrappers.<LotwCert>lambdaQuery()
                    .eq(LotwCert::getUserId, user.id()).eq(LotwCert::getCallsign, base).last("LIMIT 1"));
            if (baseCert != null) {
                log.info("LoTW 证书回退：呼号 {} 无专用证书，使用 {} 证书签名（台站呼号保留 {}）",
                        call, base, call);
                return baseCert;
            }
        }
        return null;
    }

    private PrivateKey privateKeyOf(LotwCert cert) {
        try {
            String pk = CryptoUtil.decrypt(cert.getKeyPemEnc(), props.getLotw().getSecret());
            byte[] der = Base64.getDecoder().decode(pk);
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new BizException(400, "私钥解密失败，请重新导入证书（可能更换过 GBQLOG_LOTW_SECRET）");
        }
    }

    private static Map<String, Object> certView(LotwCert c, boolean withSecret) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("callsign", c.getCallsign());
        m.put("dxcc", c.getDxcc());
        m.put("serial", c.getSerial());
        m.put("dateCreated", c.getDateCreated());
        m.put("dateExpires", c.getDateExpires());
        m.put("qsoStartDate", c.getQsoStartDate());
        m.put("qsoEndDate", c.getQsoEndDate());
        m.put("lastUpload", c.getLastUpload());
        m.put("lastUploadStatus", c.getLastUploadStatus());
        m.put("lastUploadMessage", c.getLastUploadMessage());
        m.put("expired", c.getDateExpires() != null && c.getDateExpires().isBefore(LocalDate.now()));
        if (withSecret) {
            m.put("imported", true);
        }
        return m;
    }

    private static String pemOf(X509Certificate cert) {
        try {
            String b64 = Base64.getEncoder().encodeToString(cert.getEncoded());
            StringBuilder sb = new StringBuilder("-----BEGIN CERTIFICATE-----\n");
            for (int i = 0; i < b64.length(); i += 64) {
                sb.append(b64, i, Math.min(i + 64, b64.length())).append('\n');
            }
            sb.append("-----END CERTIFICATE-----\n");
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** LoTW 证书把呼号放在这个私有 OID 里（TQSL 导出的 p12 都是这样） */
    private static final String LOTW_CALL_OID = "1.3.6.1.4.1.12348.1.1";

    /** 看起来像呼号：3~20 位字母数字与 / . _ -，且必须含字母（排除纯数字的 OU=291 之类） */
    private static final Pattern CALLSIGN_LIKE = Pattern.compile("(?=.*[A-Za-z])[A-Za-z0-9/._-]{3,20}");

    /**
     * 从证书 Subject 里取呼号。
     *
     * <p>LoTW p12 的 subject 形如
     * {@code 1.3.6.1.4.1.12348.1.1=N0CALL, CN=姓名, emailAddress=...}：呼号在私有 OID 里，
     * {@code CN} 是持证人姓名。取值顺序：① 私有 OID；② CN（仅当它看起来像呼号）；③ OU。</p>
     *
     * <p>绝不能把 CN 的姓名当呼号落库 —— 落进去之后按呼号找证书、分组上传全都会对不上。</p>
     */
    private static String extractCallsign(X509Certificate cert) {
        String dn = cert.getSubjectX500Principal().getName(X500Principal.RFC2253);
        Map<String, String> attrs = dnAttributes(dn);
        String call = normalizeCall(attrs.get(LOTW_CALL_OID));
        if (call == null) {
            call = normalizeCall(attrs.get("CN"));
        }
        if (call == null) {
            call = normalizeCall(attrs.get("OU"));
        }
        if (call == null) {
            throw new BizException(400, "证书里找不到呼号，请确认是 LoTW 导出的 .p12");
        }
        return call;
    }

    /** 去引号与空白后大写；不像呼号（如含空格的姓名、纯数字 OU）返回 {@code null} */
    private static String normalizeCall(String v) {
        if (v == null) {
            return null;
        }
        String s = v.replace("\"", "").trim();
        if (!CALLSIGN_LIKE.matcher(s).matches()) {
            return null;
        }
        return s.toUpperCase(Locale.ROOT);
    }

    /**
     * 把 DN 拆成「属性名 → 值」，键统一大写，并去掉 RFC2253 给未知 OID 加的 {@code OID.} 前缀。
     *
     * <p>逗号与加号都当分隔符；引号内的分隔符、反斜杠转义的字符不拆。</p>
     */
    private static Map<String, String> dnAttributes(String dn) {
        Map<String, String> out = new LinkedHashMap<>();
        if (dn == null || dn.isBlank()) {
            return out;
        }
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < dn.length(); i++) {
            char c = dn.charAt(i);
            if (c == '\\' && i + 1 < dn.length()) {
                cur.append(dn.charAt(i + 1));
                i++;
                continue;
            }
            if (c == '"') {
                quoted = !quoted;
                continue;
            }
            if (!quoted && (c == ',' || c == '+')) {
                parts.add(cur.toString());
                cur.setLength(0);
                continue;
            }
            cur.append(c);
        }
        parts.add(cur.toString());
        for (String part : parts) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = part.substring(0, eq).trim().toUpperCase(Locale.ROOT);
            if (key.startsWith("OID.")) {
                key = key.substring(4);
            }
            // RFC2253 会把带 / 等特殊字符的值写成 #十六进制DER（LoTW 的呼号 OID 就是），这里解回文本
            out.putIfAbsent(key, decodeDnValue(part.substring(eq + 1).trim()));
        }
        return out;
    }

    /**
     * 解 DN 值：{@code #0C0A...} 这类是 DER 编码的属性值（JDK 对需要转义的字符串会这么输出），
     * 取出其中的字符串内容；普通值原样返回。
     */
    private static String decodeDnValue(String v) {
        if (v == null || !v.startsWith("#") || v.length() < 5) {
            return v;
        }
        try {
            byte[] der = java.util.HexFormat.of().parseHex(v.substring(1));
            if (der.length < 2) {
                return null;
            }
            int tag = der[0] & 0xFF;
            int pos = 1;
            int len = der[pos++] & 0xFF;
            if ((len & 0x80) != 0) {
                int n = len & 0x7F;
                if (n == 0 || n > 3 || pos + n > der.length) {
                    return null;
                }
                len = 0;
                for (int i = 0; i < n; i++) {
                    len = (len << 8) | (der[pos++] & 0xFF);
                }
            }
            if (pos + len > der.length) {
                return null;
            }
            // 0x1E 是 BMPString（UTF-16BE），其余字符串类型按 UTF-8 取
            return new String(der, pos, len, tag == 0x1E ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** 证书里的 DXCC：TQSL 写在 OU=DXCC 或扩展里，取不到时留空由后续解析补 */
    private static Integer extractDxcc(X509Certificate cert) {
        String dn = cert.getSubjectX500Principal().getName();
        for (String part : dn.split(",")) {
            String p = part.trim();
            if (p.regionMatches(true, 0, "OU=", 0, 3)) {
                String v = p.substring(3).replace("\"", "").trim();
                try {
                    return Integer.parseInt(v);
                } catch (NumberFormatException ignored) {
                    // LoTW 证书的 OU 通常是 DXCC 编号，但也可能是别的描述
                }
            }
        }
        return null;
    }

    private static byte[] multipart(String boundary, String field, String filename, byte[] data) {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
        String tail = "\r\n--" + boundary + "--\r\n";
        byte[] h = head.getBytes(StandardCharsets.UTF_8);
        byte[] t = tail.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[h.length + data.length + t.length];
        System.arraycopy(h, 0, out, 0, h.length);
        System.arraycopy(data, 0, out, h.length, data.length);
        System.arraycopy(t, 0, out, h.length + data.length, t.length);
        return out;
    }

    private static String summarize(String text, int status) {
        if (text == null || text.isBlank()) {
            return "HTTP " + status + "（无响应内容）";
        }
        String s = text.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return "HTTP " + status + " " + (s.length() > 200 ? s.substring(0, 200) : s);
    }

    /**
     * 用 LoTW 报告补全本地空字段；只补空，不覆盖已有值。
     */
    private boolean fillFromLotwReport(Qso q, Map<String, String> r) {
        boolean changed = false;
        String reportGrid = firstNonBlank(r.get("GRIDSQUARE"), r.get("GRID"));
        if (blank(q.getGrid()) && reportGrid != null && reportGrid.length() >= 4) {
            q.setGrid(reportGrid.toUpperCase(Locale.ROOT));
            changed = true;
        }
        if (blank(q.getCountry())) {
            String country = firstNonBlank(r.get("COUNTRY"));
            if (country != null) {
                q.setCountry(country);
                changed = true;
            }
        }
        if (q.getDxcc() == null) {
            Integer dxcc = parseInt(firstNonBlank(r.get("DXCC")));
            if (dxcc != null) {
                q.setDxcc(dxcc);
                changed = true;
            }
        }
        if (blank(q.getCont())) {
            String cont = firstNonBlank(r.get("CONT"));
            if (cont != null) {
                q.setCont(cont.toUpperCase(Locale.ROOT));
                changed = true;
            }
        }
        if (q.getCqz() == null) {
            Integer cqz = parseInt(firstNonBlank(r.get("CQZ")));
            if (cqz != null) {
                q.setCqz(cqz);
                changed = true;
            }
        }
        if (q.getItuz() == null) {
            Integer ituz = parseInt(firstNonBlank(r.get("ITUZ")));
            if (ituz != null) {
                q.setItuz(ituz);
                changed = true;
            }
        }
        if (blank(q.getState())) {
            String state = firstNonBlank(r.get("STATE"));
            if (state != null) {
                String zh = xyz.mlxkj.gbqlog.util.ChinaProvinces.zhOfCode(state);
                q.setState(zh != null ? zh : state.toUpperCase(Locale.ROOT));
                changed = true;
            }
        }
        if (blank(q.getCnty())) {
            String cnty = firstNonBlank(r.get("CNTY"));
            if (cnty != null) {
                q.setCnty(cnty);
                changed = true;
            }
        }
        if (blank(q.getIota())) {
            String iota = firstNonBlank(r.get("IOTA"));
            if (iota != null) {
                q.setIota(iota.toUpperCase(Locale.ROOT));
                changed = true;
            }
        }
        if (blank(q.getPfx())) {
            String pfx = firstNonBlank(r.get("PFX"));
            if (pfx != null) {
                q.setPfx(pfx.toUpperCase(Locale.ROOT));
                changed = true;
            }
        }
        if (blank(q.getSatName())) {
            String sat = firstNonBlank(r.get("SAT_NAME"));
            if (sat != null) {
                q.setSatName(xyz.mlxkj.gbqlog.util.AdifStandard.satName(sat));
                changed = true;
            }
        }
        if (blank(q.getPropMode())) {
            String prop = firstNonBlank(r.get("PROP_MODE"));
            if (prop != null) {
                q.setPropMode(prop.toUpperCase(Locale.ROOT));
                changed = true;
            } else if (!blank(q.getSatName())) {
                q.setPropMode("SAT");
                changed = true;
            }
        }
        return changed;
    }

    private static boolean blank(String v) {
        return v == null || v.isBlank();
    }

    private static Integer parseInt(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static LocalDate parseQslDate(String v, LocalDate fallback) {
        if (v == null || v.isBlank()) {
            return fallback;
        }
        try {
            return LocalDate.parse(v.trim().substring(0, 8), DATE);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String pad(String time) {
        String t = time.trim();
        while (t.length() < 6) {
            t = t + "0";
        }
        return t.length() > 6 ? t.substring(0, 6) : t;
    }

    private static String enc(String v) {
        return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
    }
}
