package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 软件内置自动更新：后端自己下载 Git Release（GitHub / Gitee）资产，写前端静态目录并替换自身 jar，
 * 然后退出；Docker 的 restart: unless-stopped 会用新 jar 拉起。
 *
 * <p>前端静态文件放在与 web 容器共享的卷 {@code /srv/gbqlog-web} 里，因此后端
 * 不需要 Docker socket，也不需要宿主机脚本。</p>
 *
 * <p>进度接口同时暴露阶段、当前操作、已下载/总字节、实时速度与预计剩余时间，
 * 前端更新弹窗据此显示细粒度进度，而不是只显示几个跳变百分比。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpdateApplyService {

    private final UpdateService updateService;
    private final SiteSettingsService siteSettings;

    @Value("${gbqlog.update.web-dir:/srv/gbqlog-web}")
    private String webDir;

    @Value("${gbqlog.update.jar-path:/app/runtime/app.jar}")
    private String jarPath;

    @Value("${gbqlog.update.enabled:true}")
    private boolean enabled;

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int COPY_BUFFER = 64 * 1024;
    private static final long REPORT_INTERVAL_NANOS = 150_000_000L;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Deque<String> logs = new ConcurrentLinkedDeque<>();
    private volatile int percent = 0;
    /** 机器可读阶段：idle / prepare / download_jar / download_dist / extract_web /
     *  replace_web / backup_jar / write_jar / done / error */
    private volatile String stage = "idle";
    /** 人类可读的当前操作。 */
    private volatile String phase = "idle";
    private volatile String assetName = "";
    private volatile long downloadedBytes = 0;
    private volatile long totalBytes = 0;
    private volatile long speedBps = 0;
    private volatile long etaSeconds = -1;
    private volatile long startedAt = 0;
    private volatile String lastError;
    private volatile String targetVersion;

    /** 每 6 小时检查一次；只有软件设置中开启自动更新才执行。 */
    @Scheduled(fixedDelayString = "${gbqlog.update.check-ms:21600000}",
               initialDelayString = "${gbqlog.update.initial-delay-ms:180000}")
    public void scheduledCheck() {
        if (!enabled || !autoUpdateEnabled()) {
            return;
        }
        try {
            Map<String, Object> info = updateService.check(true);
            if (Boolean.TRUE.equals(info.get("updateAvailable"))) {
                log.info("检测到新版本 {}，开始自动更新", info.get("latest"));
                apply();
            }
        } catch (Exception e) {
            log.warn("自动更新失败：{}", e.getMessage(), e);
        }
    }

    /** 管理员“立即更新”。 */
    public Map<String, Object> applyNow(String source) {
        if (running.get()) {
            return Map.of("started", false, "running", true, "message", "更新正在进行，请勿重复操作",
                    "percent", percent, "phase", phase);
        }
        Map<String, Object> info = updateService.selectSource(updateService.check(true), source);
        if (!Boolean.TRUE.equals(info.get("updateAvailable"))) {
            return Map.of("started", false, "message", "当前已是最新版本",
                    "current", info.get("current"), "latest", info.get("latest"));
        }
        if (!running.compareAndSet(false, true)) {
            return Map.of("started", false, "running", true, "message", "更新正在进行，请勿重复操作");
        }
        targetVersion = String.valueOf(info.get("latest"));
        resetProgress();
        startedAt = System.currentTimeMillis();
        milestone("prepare", "开始更新：" + info.get("current") + " → " + targetVersion, 2);
        setOperation("prepare", "正在准备更新…");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("started", true);
        out.put("current", info.get("current"));
        out.put("latest", info.get("latest"));
        out.put("message", "更新已开始，服务会在几秒后重启");
        new Thread(() -> {
            try {
                doApply(info);
            } catch (Exception e) {
                fail(e);
                log.warn("手动更新失败：{}", e.getMessage(), e);
            }
        }, "gbqlog-update-apply").start();
        return out;
    }

    /** 更新进度，供前端更新弹窗轮询。 */
    public Map<String, Object> progress() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("running", running.get());
        out.put("percent", percent);
        out.put("stage", stage);
        out.put("phase", phase);
        out.put("assetName", assetName);
        out.put("downloadedBytes", downloadedBytes);
        out.put("totalBytes", totalBytes);
        out.put("speedBps", speedBps);
        out.put("etaSeconds", etaSeconds);
        out.put("startedAt", startedAt);
        out.put("targetVersion", targetVersion);
        out.put("error", lastError);
        out.put("logs", new ArrayList<>(logs));
        return out;
    }

    private void resetProgress() {
        logs.clear();
        lastError = null;
        percent = 0;
        stage = "prepare";
        phase = "准备更新";
        assetName = "";
        downloadedBytes = 0;
        totalBytes = 0;
        speedBps = 0;
        etaSeconds = -1;
        startedAt = System.currentTimeMillis();
    }

    private void fail(Exception e) {
        lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        stage = "error";
        phase = "更新失败：" + lastError;
        addLog(stage, "更新失败：" + lastError, percent);
        running.set(false);
    }

    private void setOperation(String st, String op) {
        this.stage = st;
        this.phase = op;
    }

    /** 记录一个阶段性日志，并把百分比往前推进（不用于高频传输刷新）。 */
    private void milestone(String st, String line, int pct) {
        logs.addLast(LocalTime.now().format(LOG_TIME) + "  " + line);
        while (logs.size() > 200) {
            logs.removeFirst();
        }
        if (pct > percent) {
            percent = Math.min(100, pct);
        }
        stage = st;
        phase = line;
        log.info("[update] {} ({}%)", line, percent);
    }

    private void addLog(String st, String line, int pct) {
        logs.addLast(LocalTime.now().format(LOG_TIME) + "  " + line);
        while (logs.size() > 200) {
            logs.removeFirst();
        }
        stage = st;
        phase = line;
        if (pct > percent) {
            percent = Math.min(100, pct);
        }
    }

    private void reportTransfer(String st, String op, String asset, long done, long total,
                                long speed, long eta, int pct) {
        this.stage = st;
        this.phase = op;
        this.assetName = asset == null ? "" : asset;
        this.downloadedBytes = Math.max(0, done);
        this.totalBytes = Math.max(0, total);
        this.speedBps = Math.max(0, speed);
        this.etaSeconds = eta;
        if (pct > percent) {
            percent = Math.min(100, pct);
        }
    }

    private boolean autoUpdateEnabled() {
        Object v = siteSettings.publicView().get("autoUpdate");
        return v == null || Boolean.parseBoolean(String.valueOf(v));
    }

    /** 定时自动更新入口。 */
    public void apply() throws Exception {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Map<String, Object> info = updateService.check(true);
        if (!Boolean.TRUE.equals(info.get("updateAvailable"))) {
            running.set(false);
            return;
        }
        targetVersion = String.valueOf(info.get("latest"));
        resetProgress();
        milestone("prepare", "开始自动更新：" + info.get("current") + " → " + targetVersion, 2);
        setOperation("prepare", "正在准备更新…");
        try {
            doApply(info);
        } catch (Exception e) {
            fail(e);
            throw e;
        }
    }

    /** 下载资产、替换前端目录和自身 jar，然后退出让容器重启。 */
    private void doApply(Map<String, Object> info) throws Exception {
        String latest = String.valueOf(info.get("latest"));
        String serverUrl = string(info.get("serverUrl"));
        String distUrl = string(info.get("distUrl"));
        if (serverUrl == null || distUrl == null) {
            throw new IllegalStateException("发布包缺少 gbqlog-server.jar 或 gbqlog-dist.tar.gz 资产");
        }
        String serverName = firstNonBlank(string(info.get("serverName")), fileName(serverUrl));
        String distName = firstNonBlank(string(info.get("distName")), fileName(distUrl));
        milestone("prepare", "已找到 Release 资产：" + serverName + "、" + distName, 3);
        Path tmp = Files.createTempDirectory("gbqlog-update-");
        boolean reboot = false;
        try {
            Path jar = tmp.resolve("app.jar");
            Path dist = tmp.resolve("dist.tar.gz");
            download(serverUrl, jar, "download_jar", "正在下载后端 JAR…", serverName, 3, 38);
            milestone("download_jar", "后端 JAR 下载完成（" + formatBytes(Files.size(jar)) + "）", 38);

            download(distUrl, dist, "download_dist", "正在下载前端资源…", distName, 38, 55);
            milestone("download_dist", "前端资源下载完成（" + formatBytes(Files.size(dist)) + "）", 55);

            Path web = Path.of(webDir);
            Path distDir = tmp.resolve("dist");
            Files.createDirectories(distDir);
            setOperation("extract_web", "正在解压前端资源…");
            reportTransfer("extract_web", "正在解压前端资源…", distName, 0, 0, 0, -1, 56);
            run("tar", "-xzf", dist.toString(), "-C", distDir.toString());
            milestone("extract_web", "前端解压完成", 64);
            if (!Files.isRegularFile(distDir.resolve("index.html"))) {
                throw new IllegalStateException("前端资产缺少 index.html");
            }
            if (!Files.isDirectory(web)) {
                throw new IllegalStateException("共享前端目录不存在：" + web);
            }
            ensureWritable(web);
            replaceTree(distDir, web);
            milestone("replace_web", "前端文件已替换", 80);

            Path target = effectiveJarPath();
            ensureWritable(target.getParent());
            Path backup = target.resolveSibling("app.jar.bak");
            if (Files.isRegularFile(target)) {
                copyWithProgress(target, backup, "backup_jar", "正在备份后端 JAR…", 80, 84);
                milestone("backup_jar", "后端 JAR 已备份", 84);
            } else {
                milestone("backup_jar", "未发现旧后端 JAR，跳过备份", 84);
            }
            copyWithProgress(jar, target, "write_jar", "正在替换后端 JAR…", 84, 96);
            // 运行版本标记：排障时可确认卷里的实际版本
            Files.writeString(target.resolveSibling("version"), latest + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
            reboot = true;
            milestone("done", "后端 JAR 已替换，准备重启服务", 100);
            writeLog("更新到 " + latest + "，准备重启");
            log.info("后端 jar 已替换，2 秒后退出让容器重启");
            // 让最后轮询能拿到 100% 完成状态，再进入重启探测
            running.set(false);
        } finally {
            try (var walk = Files.walk(tmp)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignore) { }
                });
            } catch (Exception ignore) {
            }
            if (reboot) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ignore) {
                }
                Runtime.getRuntime().halt(0);
            } else {
                running.set(false);
            }
        }
    }

    /**
     * 实际写入的 jar 路径。新部署是命名卷 {@code /app/runtime/app.jar}；
     * 老 compose 还没挂卷时回退到 {@code /app/app.jar}，保证升级前还能更新，
     * 迁移完卷后再切到新路径。
     */
    private Path effectiveJarPath() {
        Path preferred = Path.of(jarPath);
        if (Files.isDirectory(preferred.getParent())) {
            return preferred;
        }
        Path legacy = Path.of("/app/app.jar");
        if (Files.isDirectory(legacy.getParent())) {
            log.warn("运行目录 {} 不存在，回退到旧路径 {}；请迁移 app-runtime 卷",
                    preferred.getParent(), legacy);
            return legacy;
        }
        return preferred;
    }

    /**
     * 流式下载并按字节实时上报：总字节来自 Content-Length，速度按本次传输平均速率计算，
     * 百分比映射到 [pctStart, pctEnd]，每个阶段只占全局进度的一部分。
     */
    private void download(String url, Path target, String st, String op, String asset,
                          int pctStart, int pctEnd) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "GBQlog-updater")
                .GET().build();
        reportTransfer(st, op, asset, 0, 0, 0, -1, pctStart);
        HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("下载失败 HTTP " + resp.statusCode() + "：" + asset);
        }
        long total = resp.headers().firstValueAsLong("Content-Length").orElse(0L);
        long started = System.nanoTime();
        long lastReport = 0L;
        long done = 0L;
        try (InputStream in = resp.body(); OutputStream out = Files.newOutputStream(target)) {
            byte[] buf = new byte[COPY_BUFFER];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                long now = System.nanoTime();
                if (now - lastReport >= REPORT_INTERVAL_NANOS || (total > 0 && done >= total)) {
                    lastReport = now;
                    long elapsedNs = Math.max(1L, now - started);
                    long speed = done * 1_000_000_000L / elapsedNs;
                    long eta = total > 0 && speed > 0 ? Math.max(0L, (total - done) / speed) : -1L;
                    int pct = total > 0
                            ? pctStart + (int) ((pctEnd - pctStart) * Math.min(1.0, (double) done / total))
                            : pctStart;
                    reportTransfer(st, op, asset, done, total, speed, eta, pct);
                }
            }
        }
        if (Files.size(target) < 1024 * 1024) {
            throw new IllegalStateException("下载文件过小：" + asset);
        }
        long finalTotal = total > 0 ? total : done;
        reportTransfer(st, op, asset, done, finalTotal, 0, 0, pctEnd);
    }

    /** 本地文件复制并上报进度（备份/替换 jar）。 */
    private void copyWithProgress(Path from, Path to, String st, String op,
                                  int pctStart, int pctEnd) throws Exception {
        long total = Files.size(from);
        long started = System.nanoTime();
        long lastReport = 0L;
        long done = 0L;
        reportTransfer(st, op, from.getFileName().toString(), 0, total, 0, -1, pctStart);
        try (InputStream in = Files.newInputStream(from); OutputStream out = Files.newOutputStream(to)) {
            byte[] buf = new byte[COPY_BUFFER];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                long now = System.nanoTime();
                if (now - lastReport >= REPORT_INTERVAL_NANOS || done >= total) {
                    lastReport = now;
                    long elapsedNs = Math.max(1L, now - started);
                    long speed = done * 1_000_000_000L / elapsedNs;
                    int pct = total > 0
                            ? pctStart + (int) ((pctEnd - pctStart) * Math.min(1.0, (double) done / total))
                            : pctStart;
                    reportTransfer(st, op, from.getFileName().toString(), done, total, speed, 0, pct);
                }
            }
        }
        reportTransfer(st, op, from.getFileName().toString(), done, total, 0, 0, pctEnd);
    }

    /**
     * 共享目录必须对当前进程可写，否则会在替换到一半时抛 AccessDeniedException
     * （线上就是这么炸的：卷里的文件是 root:root，而后端以 uid 100 运行）。
     *
     * <p>提前探测并给出可直接执行的修复命令，比让用户看一串 Java 堆栈强。</p>
     */
    private void ensureWritable(Path dir) throws Exception {
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("共享前端目录不存在：" + dir);
        }
        Path probe = dir.resolve(".gbqlog-write-probe");
        try {
            Files.writeString(probe, "ok");
            Files.deleteIfExists(probe);
        } catch (java.nio.file.AccessDeniedException e) {
            throw new IllegalStateException("共享前端目录不可写（" + dir + "）。"
                    + "通常是卷内文件属主是 root，而后端以 uid 100 运行；"
                    + "在宿主机执行 docker exec -u root gbqlog-backend chown -R 100:101 /srv/gbqlog-web 后重试。");
        }
    }

    /**
     * 用「先落地、再清理」的方式替换前端目录，避免出现「旧文件已删、新文件没写完」
     * 导致站点直接 404 的窗口。
     */
    private void replaceTree(Path from, Path to) throws Exception {
        Path staging = to.resolve(".gbqlog-staging");
        deleteRecursively(staging);
        Files.createDirectories(staging);
        copyTree(from, staging);

        int totalFiles = countFiles(staging);
        int doneFiles = 0;
        // 逐个覆盖到正式目录，全部成功后才清理旧文件
        try (var walk = Files.walk(staging)) {
            for (Path src : walk.filter(Files::isRegularFile).toList()) {
                Path dst = to.resolve(staging.relativize(src).toString());
                try {
                    Files.createDirectories(dst.getParent());
                    Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) {
                    throw new IllegalStateException("写入前端文件失败：" + dst.getFileName()
                            + "（" + e.getClass().getSimpleName() + ": " + e.getMessage() + "）");
                }
                doneFiles++;
                int pct = 64 + (int) (16.0 * doneFiles / Math.max(1, totalFiles));
                reportTransfer("replace_web", "正在替换前端文件（" + doneFiles + "/" + totalFiles + "）…",
                        "前端静态文件", 0, 0, 0, -1, pct);
            }
        }

        // 删掉新版本里已不存在的旧文件（空目录一并清掉）
        try (var walk = Files.walk(to)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                if (p.equals(to) || p.startsWith(staging)) {
                    continue;
                }
                try {
                    if (Files.isDirectory(p)) {
                        try (var children = Files.list(p)) {
                            if (children.findAny().isEmpty()) {
                                Files.deleteIfExists(p);
                            }
                        }
                    } else if (!Files.exists(from.resolve(to.relativize(p).toString()))) {
                        Files.deleteIfExists(p);
                    }
                } catch (Exception ignore) {
                    // 清理失败不影响站点：多留一个旧文件而已
                }
            }
        }
        deleteRecursively(staging);
    }

    private int countFiles(Path dir) throws Exception {
        try (var walk = Files.walk(dir)) {
            return (int) walk.filter(Files::isRegularFile).count();
        }
    }

    private void deleteRecursively(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignore) { }
            });
        }
    }

    private void copyTree(Path from, Path to) throws Exception {
        try (var walk = Files.walk(from)) {
            walk.forEach(src -> {
                try {
                    Path dst = to.resolve(from.relativize(src).toString());
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(dst);
                    } else {
                        Files.createDirectories(dst.getParent());
                        Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    private void run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        int code = p.waitFor();
        if (code != 0) {
            throw new IllegalStateException("命令失败 " + String.join(" ", cmd) + "：" + out);
        }
    }

    private void writeLog(String text) {
        try {
            Path log = Path.of("/app/logs/update.log");
            Files.createDirectories(log.getParent());
            Files.writeString(log, java.time.LocalDateTime.now() + " " + text + System.lineSeparator(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception ignore) {
        }
    }

    private static String string(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static String fileName(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        String clean = q >= 0 ? url.substring(0, q) : url;
        int slash = clean.lastIndexOf('/');
        return slash >= 0 ? clean.substring(slash + 1) : clean;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : (b == null ? "" : b);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f MB", mb);
        return String.format("%.2f GB", mb / 1024.0);
    }
}