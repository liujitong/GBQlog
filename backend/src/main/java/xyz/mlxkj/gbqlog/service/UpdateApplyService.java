package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.Deque;
import java.util.ArrayList;
import java.util.List;

/**
 * 软件内置自动更新：后端自己下载 Release 资产，写前端静态目录并替换自身 jar，
 * 然后退出；Docker 的 restart: unless-stopped 会用新 jar 拉起。
 *
 * <p>前端静态文件放在与 web 容器共享的卷 {@code /srv/gbqlog-web} 里，因此后端
 * 不需要 Docker socket，也不需要宿主机脚本。</p>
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

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Deque<String> logs = new ConcurrentLinkedDeque<>();
    private volatile int percent = 0;
    private volatile String phase = "idle";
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
        logs.clear();
        lastError = null;
        percent = 0;
        phase = "准备更新";
        targetVersion = String.valueOf(info.get("latest"));
        addLog("开始更新：" + info.get("current") + " → " + targetVersion, 2);
        if (!running.compareAndSet(false, true)) {
            return Map.of("started", false, "running", true, "message", "更新正在进行，请勿重复操作");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("started", true);
        out.put("current", info.get("current"));
        out.put("latest", info.get("latest"));
        out.put("message", "更新已开始，服务会在几秒后重启");
        new Thread(() -> {
            try {
                doApply(info);
            } catch (Exception e) {
                lastError = e.getMessage();
                addLog("更新失败：" + e.getMessage(), percent);
                running.set(false);
                log.warn("手动更新失败：{}", e.getMessage(), e);
            }
        }, "gbqlog-update-apply").start();
        return out;
    }

    /** 更新进度，供前端终端弹窗轮询。 */
    public Map<String, Object> progress() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("running", running.get());
        out.put("percent", percent);
        out.put("phase", phase);
        out.put("targetVersion", targetVersion);
        out.put("error", lastError);
        out.put("logs", new ArrayList<>(logs));
        return out;
    }

    private void addLog(String line, int pct) {
        logs.addLast(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                + "  " + line);
        while (logs.size() > 200) {
            logs.removeFirst();
        }
        if (pct > percent) {
            percent = Math.min(100, pct);
        }
        phase = line;
        log.info("[update] {} ({}%)", line, percent);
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
        logs.clear();
        lastError = null;
        percent = 0;
        targetVersion = String.valueOf(info.get("latest"));
        addLog("开始自动更新：" + info.get("current") + " → " + targetVersion, 2);
        try {
            doApply(info);
        } catch (Exception e) {
            lastError = e.getMessage();
            addLog("更新失败：" + e.getMessage(), percent);
            running.set(false);
            throw e;
        }
    }

    /** 下载资产、替换前端目录和自身 jar，然后退出让容器重启。 */
    private void doApply(Map<String, Object> info) throws Exception {
        String latest = String.valueOf(info.get("latest"));
        String serverUrl = string(info.get("serverUrl"));
        String distUrl = string(info.get("distUrl"));
        if (serverUrl == null || distUrl == null) {
            running.set(false);
            throw new IllegalStateException("发布包缺少 gbqlog-server.jar 或 gbqlog-dist.tar.gz 资产");
        }
        addLog("已找到 Release 资产", 8);
        Path tmp = Files.createTempDirectory("gbqlog-update-");
        boolean reboot = false;
        try {
            Path jar = tmp.resolve("app.jar");
            Path dist = tmp.resolve("dist.tar.gz");
            addLog("正在下载后端 jar…", 15);
            download(serverUrl, jar);
            addLog("后端 jar 下载完成", 45);
            addLog("正在下载前端 dist…", 48);
            download(distUrl, dist);
            addLog("前端 dist 下载完成", 65);

            Path web = Path.of(webDir);
            Path distDir = tmp.resolve("dist");
            Files.createDirectories(distDir);
            addLog("正在解压前端…", 70);
            run("tar", "-xzf", dist.toString(), "-C", distDir.toString());
            addLog("前端解压完成", 78);
            if (!Files.isRegularFile(distDir.resolve("index.html"))) {
                throw new IllegalStateException("前端资产缺少 index.html");
            }
            if (!Files.isDirectory(web)) {
                throw new IllegalStateException("共享前端目录不存在：" + web);
            }
            ensureWritable(web);
            addLog("正在替换前端文件…", 82);
            replaceTree(distDir, web);
            addLog("前端文件已替换", 88);
            log.info("前端文件已写入 {}", web);

            addLog("正在备份并替换后端 jar…", 92);
            Path target = effectiveJarPath();
            ensureWritable(target.getParent());
            Path backup = target.resolveSibling("app.jar.bak");
            if (Files.isRegularFile(target)) {
                Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.copy(jar, target, StandardCopyOption.REPLACE_EXISTING);
            // 运行版本标记：排障时可确认卷里的实际版本
            Files.writeString(target.resolveSibling("version"), latest + "\n",
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
            reboot = true;
            addLog("后端 jar 已替换，准备重启服务", 100);
            writeLog("更新到 " + latest + "，准备重启");
            log.info("后端 jar 已替换，2 秒后退出让容器重启");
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

    private void download(String url, Path target) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "GBQlog-updater")
                .GET().build();
        HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("下载失败 HTTP " + resp.statusCode());
        }
        try (InputStream in = resp.body()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        if (Files.size(target) < 1024 * 1024) {
            throw new IllegalStateException("下载文件过小：" + target);
        }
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
}