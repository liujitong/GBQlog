package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.AuditLog;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Device;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.AuditLogMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 系统仪表板：只做运行状态、数据资产、处理量和存储跨度。
 *
 * <p>QSO 的波段/模式/DXCC/趋势等分析属于统计分析页，不在这里重复。</p>
 *
 * <p>安全边界：主机资源、数据库大小、上传目录、审计处理量只对 SYSTEM_ADMIN
 * 返回；普通用户只拿到其可读日志簿范围内的聚合计数和时间跨度。接口不返回
 * 主机名、IP、环境变量、密钥、容器 ID、文件系统绝对路径。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    private final AppProperties props;
    private final JdbcTemplate jdbc;
    private final AppUserMapper userMapper;
    private final LogbookMapper logbookMapper;
    private final QsoMapper qsoMapper;
    private final QslCardMapper cardMapper;
    private final CallsignMapper callsignMapper;
    private final StationMapper stationMapper;
    private final DeviceMapper deviceMapper;
    private final AuditLogMapper auditMapper;

    @org.springframework.beans.factory.annotation.Value("${gbqlog.upload-dir:/app/uploads}")
    private String uploadDir;

    private volatile Map<String, Object> systemCache;
    private volatile long systemCacheAt;

    public Map<String, Object> overview(AuthUser user) {
        List<Logbook> books = readableLogbooks(user);
        List<Long> logbookIds = books.stream().map(Logbook::getId).toList();
        List<Qso> qsos = logbookIds.isEmpty() ? List.of()
                : qsoMapper.selectList(Wrappers.<Qso>lambdaQuery()
                        .in(Qso::getLogbookId, logbookIds)
                        .eq(Qso::getDeleted, false)
                        .select(Qso::getLogbookId, Qso::getQsoTimeUtc, Qso::getCountry));
        boolean admin = user.isAdmin();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("admin", admin);
        out.put("generatedAt", LocalDateTime.now(java.time.ZoneOffset.UTC));
        out.put("data", dataAssets(user, books, qsos));
        out.put("system", admin ? systemInfo() : null);
        return out;
    }

    private Map<String, Object> dataAssets(AuthUser user, List<Logbook> books, List<Qso> qsos) {
        Map<String, Object> d = new LinkedHashMap<>();
        boolean admin = user.isAdmin();
        Set<String> bookCallsigns = new LinkedHashSet<>();
        for (Logbook b : books) {
            if (b.getCallsign() != null && !b.getCallsign().isBlank()) bookCallsigns.add(b.getCallsign());
        }
        List<Long> logbookIds = books.stream().map(Logbook::getId).toList();
        long qsoTotal = qsos.size();
        long cards = logbookIds.isEmpty() ? 0
                : cardMapper.selectCount(Wrappers.<QslCard>lambdaQuery().in(QslCard::getLogbookId, logbookIds));
        long callsigns;
        long stations;
        long devices;
        long users = 0;
        if (admin) {
            callsigns = callsignMapper.selectCount(null);
            stations = stationMapper.selectCount(null);
            devices = deviceMapper.selectCount(null);
            users = userMapper.selectCount(null);
        } else {
            var csQuery = Wrappers.<Callsign>lambdaQuery();
            if (bookCallsigns.isEmpty()) {
                csQuery.eq(Callsign::getUserId, user.id());
            } else {
                csQuery.and(w -> w.eq(Callsign::getUserId, user.id())
                        .or().in(Callsign::getCallsign, bookCallsigns));
            }
            callsigns = callsignMapper.selectCount(csQuery);
            if (bookCallsigns.isEmpty()) {
                stations = stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                        .eq(Station::getOwnerUserId, user.id()));
            } else {
                stations = stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                        .and(w -> w.eq(Station::getOwnerUserId, user.id())
                                .or().in(Station::getBaseCallsign, bookCallsigns)));
            }
            devices = deviceMapper.selectCount(Wrappers.<Device>lambdaQuery()
                    .eq(Device::getOwnerUserId, user.id()));
        }

        LocalDateTime earliest = null;
        LocalDateTime latest = null;
        Map<Integer, Long> byYear = new TreeMap<>();
        Map<Long, Long> byBook = new LinkedHashMap<>();
        Set<String> dxccSet = new LinkedHashSet<>();
        Set<java.time.LocalDate> activeDaySet = new LinkedHashSet<>();
        for (Qso q : qsos) {
            LocalDateTime t = q.getQsoTimeUtc();
            if (t != null) {
                if (earliest == null || t.isBefore(earliest)) earliest = t;
                if (latest == null || t.isAfter(latest)) latest = t;
                byYear.merge(t.getYear(), 1L, Long::sum);
                activeDaySet.add(t.toLocalDate());
            }
            if (q.getLogbookId() != null) byBook.merge(q.getLogbookId(), 1L, Long::sum);
            String c = q.getCountry();
            if (c != null && !c.isBlank() && !"Unknown".equalsIgnoreCase(c)) {
                dxccSet.add(c.trim());
            }
        }
        List<Map<String, Object>> years = new ArrayList<>();
        byYear.forEach((year, count) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", year);
            row.put("count", count);
            years.add(row);
        });
        List<Map<String, Object>> logbookRows = new ArrayList<>();
        for (Logbook b : books) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", b.getId());
            row.put("name", b.getName());
            row.put("count", byBook.getOrDefault(b.getId(), 0L));
            logbookRows.add(row);
        }
        logbookRows.sort(Comparator.comparingLong((Map<String, Object> m) -> (Long) m.get("count")).reversed());

        d.put("qsoTotal", qsoTotal);
        d.put("dxcc", dxccSet.size());
        d.put("activeDays", activeDaySet.size());
        d.put("logbooks", books.size());
        d.put("callsigns", callsigns);
        d.put("stations", stations);
        d.put("devices", devices);
        d.put("cards", cards);
        if (admin) d.put("users", users);
        d.put("earliestQso", earliest);
        d.put("latestQso", latest);
        d.put("spanDays", earliest == null || latest == null
                ? 0 : Duration.between(earliest, latest).toDays());
        d.put("spanMonths", earliest == null || latest == null
                ? 0 : java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(earliest), YearMonth.from(latest)));
        d.put("years", years);
        d.put("logbookRows", logbookRows);
        // 处理量只对管理员展示：审计日志是全局运维数据，不能泄露给普通用户。
        d.put("processing", admin ? processing() : null);
        return d;
    }

    private Map<String, Object> processing() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("imports", auditCount("QSO_IMPORT", "LEGACY_IMPORT", "SETUP_IMPORT_SQL"));
        p.put("exports", auditCount("QSO_EXPORT_CSV"));
        p.put("lotw", auditCount("LOTW_UPLOAD", "LOTW_DOWNLOAD"));
        p.put("eqsl", auditCount("EQSL_SEND"));
        p.put("cardsSigned", auditCount("CARD_PUBLIC_SIGN"));
        return p;
    }

    private long auditCount(String... actions) {
        long n = 0;
        for (String action : actions) {
            n += auditMapper.selectCount(Wrappers.<AuditLog>lambdaQuery().eq(AuditLog::getAction, action));
        }
        return n;
    }

    private Map<String, Object> systemInfo() {
        long now = System.currentTimeMillis();
        if (systemCache != null && now - systemCacheAt < 5000) {
            return systemCache;
        }
        Map<String, Object> s = new LinkedHashMap<>();
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        com.sun.management.OperatingSystemMXBean os =
                (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

        s.put("version", props.getVersion());
        s.put("deployment", detectDeployment());
        s.put("uptimeSeconds", runtime.getUptime() / 1000);
        s.put("startedAt", LocalDateTime.ofInstant(Instant.ofEpochMilli(runtime.getStartTime()), java.time.ZoneOffset.UTC));
        s.put("status", "RUNNING");

        Map<String, Object> resources = new LinkedHashMap<>();
        double cpu = os.getCpuLoad();
        resources.put("cpuPercent", cpu < 0 ? null : Math.round(cpu * 1000) / 10.0);
        double procCpu = os.getProcessCpuLoad();
        resources.put("processCpuPercent", procCpu < 0 ? null : Math.round(procCpu * 1000) / 10.0);
        resources.put("loadAverage", os.getSystemLoadAverage() < 0 ? null
                : Math.round(os.getSystemLoadAverage() * 100) / 100.0);
        resources.put("cores", os.getAvailableProcessors());
        long total = os.getTotalMemorySize();
        long free = os.getFreeMemorySize();
        long used = Math.max(0, total - free);
        resources.put("memoryTotalBytes", total);
        resources.put("memoryUsedBytes", used);
        resources.put("memoryPercent", total <= 0 ? null : Math.round(used * 1000.0 / total) / 10.0);
        long heapUsed = memory.getHeapMemoryUsage().getUsed();
        long heapMax = memory.getHeapMemoryUsage().getMax();
        resources.put("jvmHeapUsedBytes", heapUsed);
        resources.put("jvmHeapMaxBytes", heapMax);
        resources.put("jvmHeapPercent", heapMax <= 0 ? null : Math.round(heapUsed * 1000.0 / heapMax) / 10.0);
        resources.put("jvmThreads", threads.getThreadCount());
        long gcCount = 0, gcTime = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (gc.getCollectionCount() > 0) gcCount += gc.getCollectionCount();
            if (gc.getCollectionTime() > 0) gcTime += gc.getCollectionTime();
        }
        resources.put("gcCount", gcCount);
        resources.put("gcTimeMs", gcTime);

        Map<String, Object> storage = new LinkedHashMap<>();
        try {
            FileStoreInfo disk = rootDisk();
            storage.put("diskTotalBytes", disk.total());
            storage.put("diskUsableBytes", disk.usable());
            storage.put("diskPercent", disk.total() <= 0 ? null
                    : Math.round((disk.total() - disk.usable()) * 1000.0 / disk.total()) / 10.0);
        } catch (Exception e) {
            storage.put("diskTotalBytes", null);
            storage.put("diskUsableBytes", null);
            storage.put("diskPercent", null);
        }
        storage.put("uploadBytes", directorySize(uploadDir));
        storage.put("databaseBytes", databaseBytes());
        resources.put("storage", storage);

        Map<String, Object> host = new LinkedHashMap<>();
        host.put("os", System.getProperty("os.name"));
        host.put("osVersion", System.getProperty("os.version"));
        host.put("arch", System.getProperty("os.arch"));
        host.put("cpuModel", cpuModel());
        host.put("cores", os.getAvailableProcessors());
        host.put("memoryTotalBytes", total);
        host.put("containerMemoryLimitBytes", cgroupMemoryLimit());
        host.put("containerMemoryUsedBytes", cgroupMemoryUsed());
        resources.put("host", host);

        Map<String, Object> db = new LinkedHashMap<>();
        long begin = System.nanoTime();
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            db.put("status", "UP");
            db.put("latencyMs", Math.round((System.nanoTime() - begin) / 10_000.0) / 100.0);
        } catch (Exception e) {
            db.put("status", "DOWN");
            db.put("latencyMs", null);
        }

        s.put("resources", resources);
        s.put("database", db);
        List<Map<String, Object>> components = new ArrayList<>();
        components.add(component("应用服务", "运行中"));
        components.add(component("数据库", "UP".equals(db.get("status")) ? "正常" : "异常"));
        s.put("components", components);
        systemCache = s;
        systemCacheAt = now;
        return s;
    }

    private static Map<String, Object> component(String name, String status) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("status", status);
        return m;
    }

    private String detectDeployment() {
        try {
            if (Files.exists(Paths.get("/.dockerenv"))) return "Docker 容器";
            if (Files.exists(Paths.get("/run/.containerenv"))) return "容器";
            String cgroup = Files.exists(Paths.get("/proc/1/cgroup"))
                    ? Files.readString(Paths.get("/proc/1/cgroup")) : "";
            if (cgroup.contains("docker") || cgroup.contains("kubepods")) return "Docker 容器";
        } catch (Exception ignore) {
        }
        return "本地 JAR";
    }

    private long directorySize(String dir) {
        if (dir == null || dir.isBlank()) return 0;
        Path root = Paths.get(dir);
        if (!Files.isDirectory(root)) return 0;
        try (var stream = Files.walk(root, 8)) {
            return stream.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (Exception e) {
                    return 0;
                }
            }).sum();
        } catch (Exception e) {
            return 0;
        }
    }

    private Long databaseBytes() {
        try {
            Long v = jdbc.queryForObject(
                    "SELECT SUM(data_length + index_length) FROM information_schema.tables WHERE table_schema = DATABASE()",
                    Long.class);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return null;
        }
    }

    private String cpuModel() {
        try {
            for (String line : Files.readAllLines(Paths.get("/proc/cpuinfo"))) {
                if (line.startsWith("model name")) {
                    int i = line.indexOf(':');
                    if (i >= 0) return line.substring(i + 1).trim();
                }
            }
        } catch (Exception ignore) {
        }
        return null;
    }

    private Long cgroupMemoryLimit() {
        for (String p : List.of("/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes")) {
            Long v = readLong(p);
            if (v != null && v > 0 && v < Long.MAX_VALUE / 2) return v;
        }
        return null;
    }

    private Long cgroupMemoryUsed() {
        for (String p : List.of("/sys/fs/cgroup/memory.current", "/sys/fs/cgroup/memory/memory.usage_in_bytes")) {
            Long v = readLong(p);
            if (v != null && v > 0) return v;
        }
        return null;
    }

    private Long readLong(String path) {
        try {
            String s = Files.readString(Paths.get(path)).trim();
            return Long.parseLong(s);
        } catch (Exception e) {
            return null;
        }
    }

    private FileStoreInfo rootDisk() throws Exception {
        File file = new File(".");
        var store = Files.getFileStore(file.toPath());
        return new FileStoreInfo(store.getTotalSpace(), store.getUsableSpace());
    }

    private record FileStoreInfo(long total, long usable) {
    }

    private List<Logbook> readableLogbooks(AuthUser user) {
        return user.isAdmin()
                ? logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery())
                : logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                        .inSql(Logbook::getId, "SELECT logbook_id FROM logbook_operator WHERE user_id = " + user.id()
                                + (user.isVisitor() ? " AND role = 'VIEWER'" : "")));
    }
}