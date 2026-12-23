package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.QslImage;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.QslImageMapper;
import xyz.mlxkj.gbqlog.util.Texts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;

/** QSL 卡片图片库：按编号管理卡面图，寄卡时选编号即可复用。 */
@Service
@RequiredArgsConstructor
public class QslImageService {

    private final QslImageMapper mapper;
    private final QslCardMapper cardMapper;

    /** 本地上传目录：容器内默认 /app/uploads，可通过 GBQLOG_UPLOAD_DIR 覆盖 */
    @Value("${gbqlog.upload-dir:/app/uploads}")
    private String uploadDir;

    public List<QslImage> list(String keyword) {
        var w = Wrappers.<QslImage>lambdaQuery();
        if (Texts.hasText(keyword)) {
            String k = keyword.trim();
            w.and(q -> q.like(QslImage::getCode, k)
                    .or().like(QslImage::getName, k)
                    .or().like(QslImage::getNote, k));
        }
        List<QslImage> list = mapper.selectList(w.orderByDesc(QslImage::getCode));
        for (QslImage img : list) {
            String issue = faceIssue(img.getImageUrl());
            img.setFaceIssue(issue);
            img.setFaceState(issue == null ? "OK" : (Texts.hasText(img.getImageUrl()) ? "INVALID" : "MISSING"));
        }
        return list;
    }

    /** 批量按编号查图，QSL 列表一次取回，避免每张卡查一次库。 */
    public java.util.Map<String, QslImage> byCodes(java.util.Collection<String> codes) {
        java.util.Map<String, QslImage> out = new java.util.HashMap<>();
        if (codes == null || codes.isEmpty()) {
            return out;
        }
        java.util.List<String> list = codes.stream().filter(Texts::hasText)
                .map(String::trim).distinct().toList();
        if (list.isEmpty()) {
            return out;
        }
        for (QslImage img : mapper.selectList(Wrappers.<QslImage>lambdaQuery()
                .in(QslImage::getCode, list))) {
            out.put(img.getCode(), img);
        }
        return out;
    }

    public QslImage byCode(String code) {
        if (!Texts.hasText(code)) {
            return null;
        }
        return mapper.selectOne(Wrappers.<QslImage>lambdaQuery()
                .eq(QslImage::getCode, code.trim()).last("LIMIT 1"));
    }

    /** 保存本地图片，返回可访问的 URL（文件名随机，仅本系统使用）。 */
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, long[]> faceCache = new ConcurrentHashMap<>();
    private static final long FACE_CACHE_MS = 5 * 60 * 1000L;
    private static final String INVALID_FACE = "卡面图片失效，请重新上传";

    public String saveUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择要上传的图片");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!contentType.startsWith("image/")) {
            throw new BizException(400, "只允许上传图片文件");
        }
        if (file.getSize() > 20 * 1024 * 1024) {
            throw new BizException(400, "图片不能超过 20MB");
        }
        String ext = switch (contentType) {
            case "image/png" -> ".png";
            case "image/jpeg", "image/jpg" -> ".jpg";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> ".img";
        };
        String name = UUID.randomUUID().toString().replace("-", "") + ext;
        try {
            Path dir = Paths.get(uploadDir, "qsl");
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name).toFile());
        } catch (IOException e) {
            throw new BizException(500, "图片保存失败：" + e.getMessage());
        }
        return "/api/public/qsl-image/" + name;
    }

    /** 保存二进制图片（迁移遗留外链时复用）。 */
    public String saveBytes(byte[] data, String contentType) {
        if (data == null || data.length == 0) throw new BizException(400, "图片内容为空");
        String ext = switch (contentType == null ? "" : contentType.toLowerCase(Locale.ROOT)) {
            case "image/png" -> ".png";
            case "image/jpeg", "image/jpg" -> ".jpg";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> ".png";
        };
        String name = UUID.randomUUID().toString().replace("-", "") + ext;
        try {
            Path dir = Paths.get(uploadDir, "qsl");
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), data);
        } catch (IOException e) {
            throw new BizException(500, "图片保存失败：" + e.getMessage());
        }
        return "/api/public/qsl-image/" + name;
    }

    /** 自动生成编号的图片库条目（管理员补图上传时使用）。 */
    public QslImage createAuto(String imageUrl) {
        String code = generateCode();
        QslImage img = new QslImage();
        img.setCode(code);
        img.setName("补图 " + code);
        img.setImageUrl(imageUrl);
        img.setNote("管理员补图创建");
        mapper.insert(img);
        return img;
    }

    /**
     * 检查卡面 URL 是否有效：本站上传文件必须存在；https 外链必须返回图片且不是 HTML。
     * 返回 null 表示有效，否则返回可读原因。
     */
    public String faceIssue(String url) {
        if (!Texts.hasText(url)) return "卡面缺失";
        String u = url.trim();
        if (u.startsWith("/api/public/qsl-image/")) {
            String name = u.substring("/api/public/qsl-image/".length());
            if (!name.matches("[a-f0-9]{32}\\.(png|jpg|jpeg|webp|gif|img)")) return INVALID_FACE;
            return Files.isRegularFile(Paths.get(uploadDir, "qsl", name)) ? null : INVALID_FACE;
        }
        if (u.startsWith("https://")) {
            long now = System.currentTimeMillis();
            long[] cached = faceCache.get(u);
            if (cached != null && now - cached[0] < FACE_CACHE_MS) return cached[1] == 1 ? null : INVALID_FACE;
            boolean ok = false;
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(u))
                        .timeout(Duration.ofSeconds(5)).header("User-Agent", "GBQlog-face-check/1.0")
                        .GET().build();
                HttpResponse<byte[]> resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
                String ct = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
                byte[] body = resp.body();
                ok = resp.statusCode() >= 200 && resp.statusCode() < 300
                        && ct.startsWith("image/") && body != null && body.length > 16
                        && !ct.contains("text/html");
            } catch (Exception ignore) {
                ok = false;
            }
            faceCache.put(u, new long[]{now, ok ? 1 : 0});
            return ok ? null : INVALID_FACE;
        }
        if (u.startsWith("/")) return INVALID_FACE;
        return "卡面地址不合法（仅允许本站上传图片或 https 图片）";
    }

    /** 写入前校验：必须是非空的合法图片 URL，失败抛 400。 */
    public void validateUrlForWrite(String url) {
        if (!Texts.hasText(url)) throw new BizException(400, "卡面不能为空，请选择卡片图片库或电子卡模板背景图");
        String u = url.trim();
        if (!(u.startsWith("/api/public/qsl-image/") || u.startsWith("https://"))) {
            throw new BizException(400, "卡面地址不合法：仅允许本站上传图片（/api/public/qsl-image/...）或 https 图片");
        }
        String issue = faceIssue(u);
        if (issue != null) {
            throw new BizException(400, u.startsWith("/api/public/") ? INVALID_FACE : "卡面图片地址不可访问或不是图片：" + issue);
        }
    }

    public void updateImageUrlByCode(String code, String imageUrl) {
        QslImage img = byCode(code);
        if (img == null) throw new BizException(404, "卡片图片编号 " + code + " 不存在");
        img.setImageUrl(imageUrl);
        mapper.updateById(img);
        faceCache.remove(imageUrl);
    }

    /** 启动时自动尝试把遗留 https://ham.mlxkj.xyz/pic/*.png 迁到本地 uploads。 */
    @EventListener(ApplicationReadyEvent.class)
    public void migrateOnReady() {
        try {
            Map<String, Object> r = migrateLegacyExternalImages();
            if (!Integer.valueOf(0).equals(r.get("migrated")) || !Integer.valueOf(0).equals(r.get("failed"))) {
                org.slf4j.LoggerFactory.getLogger(QslImageService.class).info("QSL 遗留外链迁移：{}", r);
            }
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(QslImageService.class).warn("QSL 遗留外链迁移失败", e);
        }
    }

    /** 迁移遗留外链；找不到原图的记录保留，由卡面巡检标为失效并支持重新上传。 */
    public synchronized Map<String, Object> migrateLegacyExternalImages() {
        Map<String, String> mapping = new LinkedHashMap<>();
        Set<String> urls = new java.util.LinkedHashSet<>();
        for (QslImage img : mapper.selectList(Wrappers.<QslImage>lambdaQuery()
                .like(QslImage::getImageUrl, "/pic/"))) urls.add(img.getImageUrl());
        for (QslCard c : cardMapper.selectList(Wrappers.<QslCard>lambdaQuery()
                .like(QslCard::getImageUrl, "/pic/"))) urls.add(c.getImageUrl());
        int migrated = 0, failed = 0;
        for (String url : urls) {
            String local = migrateLegacyOne(url);
            if (local == null) { failed++; continue; }
            mapping.put(url, local);
            migrated++;
        }
        for (String oldUrl : mapping.keySet()) {
            String newUrl = mapping.get(oldUrl);
            for (QslImage img : mapper.selectList(Wrappers.<QslImage>lambdaQuery().eq(QslImage::getImageUrl, oldUrl))) {
                img.setImageUrl(newUrl);
                mapper.updateById(img);
            }
            for (QslCard c : cardMapper.selectList(Wrappers.<QslCard>lambdaQuery().eq(QslCard::getImageUrl, oldUrl))) {
                c.setImageUrl(newUrl);
                cardMapper.updateById(c);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("migrated", migrated);
        out.put("failed", failed);
        out.put("remaining", failed);
        return out;
    }

    private String migrateLegacyOne(String url) {
        try {
            if (url == null || !url.contains("/pic/")) return null;
            String raw = url.substring(url.lastIndexOf('/') + 1);
            String name = URLDecoder.decode(raw, StandardCharsets.UTF_8);
            if (!name.matches("[A-Za-z0-9._-]{1,120}") || name.contains("..")) return null;
            for (String sub : new String[]{"pic", "", "qsl"}) {
                Path p = sub.isEmpty() ? Paths.get(uploadDir, name) : Paths.get(uploadDir, sub, name);
                if (Files.isRegularFile(p) && Files.size(p) > 16) {
                    String ct = name.toLowerCase(Locale.ROOT).endsWith(".png") ? "image/png"
                            : name.toLowerCase(Locale.ROOT).endsWith(".webp") ? "image/webp"
                            : name.toLowerCase(Locale.ROOT).endsWith(".gif") ? "image/gif" : "image/jpeg";
                    return saveBytes(Files.readAllBytes(p), ct);
                }
            }
            // 本地没有原图：尝试拉取；若返回首页 HTML 会被 content-type 拒绝。
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "GBQlog-migration/1.0").GET().build();
            HttpResponse<byte[]> resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            String ct = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            if (resp.statusCode() >= 200 && resp.statusCode() < 300 && ct.startsWith("image/")
                    && resp.body() != null && resp.body().length > 16 && !ct.contains("html")) {
                return saveBytes(resp.body(), ct);
            }
            return null;
        } catch (Exception ignore) {
            return null;
        }
    }

    @Transactional
    public QslImage create(String code, String name, String imageUrl, String note) {
        // 从 1.78 起编号一律由系统生成，不再接受手工编号；名称由用户自定义。
        if (!Texts.hasText(name)) {
            throw new BizException(400, "请填写卡片名称");
        }
        if (!Texts.hasText(imageUrl)) {
            throw new BizException(400, "图片地址不能为空");
        }
        validateUrlForWrite(imageUrl.trim());
        String c = generateCode();
        QslImage img = new QslImage();
        img.setCode(c);
        img.setName(name.trim());
        img.setImageUrl(imageUrl.trim());
        img.setNote(note);
        mapper.insert(img);
        return img;
    }

    @Transactional
    public QslImage update(Long id, String code, String name, String imageUrl, String note) {
        QslImage img = mapper.selectById(id);
        if (img == null) {
            throw BizException.notFound("QSL 卡片图片");
        }
        // 编号由系统决定后不可修改；编辑只改自定义名称、图片和备注。
        if (name != null) {
            if (!Texts.hasText(name)) throw new BizException(400, "卡片名称不能为空");
            img.setName(name.trim());
        }
        if (Texts.hasText(imageUrl)) {
            validateUrlForWrite(imageUrl.trim());
            img.setImageUrl(imageUrl.trim());
        }
        if (note != null) {
            img.setNote(note);
        }
        mapper.updateById(img);
        return img;
    }

    /** 仅迁移/补图修复使用：保留已有卡片引用的旧编号创建图片库记录。 */
    @Transactional
    public QslImage createWithCode(String code, String name, String imageUrl, String note) {
        String c = normalizeCode(code);
        if (c == null) throw new BizException(400, "卡片编号不能为空");
        QslImage existing = byCode(c);
        if (existing != null) return existing;
        if (!Texts.hasText(imageUrl)) throw new BizException(400, "图片地址不能为空");
        validateUrlForWrite(imageUrl.trim());
        QslImage img = new QslImage();
        img.setCode(c);
        img.setName(Texts.hasText(name) ? name.trim() : c);
        img.setImageUrl(imageUrl.trim());
        img.setNote(note);
        mapper.insert(img);
        return img;
    }

    @Transactional
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    private static String normalizeCode(String code) {
        if (!Texts.hasText(code)) {
            return null;
        }
        String c = code.trim().toUpperCase(Locale.ROOT);
        return c.length() > 64 ? c.substring(0, 64) : c;
    }

    private String generateCode() {
        for (int i = 0; i < 30; i++) {
            String c = "IMG" + java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyMMddHHmmss"))
                    + String.format("%02d", new java.util.Random().nextInt(100));
            if (byCode(c) == null) return c;
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        throw new BizException(500, "系统生成卡片编号失败，请重试");
    }
}
