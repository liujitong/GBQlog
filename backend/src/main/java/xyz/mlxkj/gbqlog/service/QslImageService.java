package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.QslImage;
import xyz.mlxkj.gbqlog.mapper.QslImageMapper;
import xyz.mlxkj.gbqlog.util.Texts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.Locale;

/** QSL 卡片图片库：按编号管理卡面图，寄卡时选编号即可复用。 */
@Service
@RequiredArgsConstructor
public class QslImageService {

    private final QslImageMapper mapper;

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
        return mapper.selectList(w.orderByDesc(QslImage::getCode));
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

    @Transactional
    public QslImage create(String code, String name, String imageUrl, String note) {
        String c = normalizeCode(code);
        if (c == null) {
            throw new BizException(400, "卡片编号不能为空");
        }
        if (!Texts.hasText(imageUrl)) {
            throw new BizException(400, "图片地址不能为空");
        }
        if (byCode(c) != null) {
            throw new BizException(400, "卡片编号 " + c + " 已存在");
        }
        QslImage img = new QslImage();
        img.setCode(c);
        img.setName(Texts.hasText(name) ? name.trim() : c);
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
        if (Texts.hasText(code)) {
            String c = normalizeCode(code);
            QslImage other = byCode(c);
            if (other != null && !other.getId().equals(id)) {
                throw new BizException(400, "卡片编号 " + c + " 已被占用");
            }
            img.setCode(c);
        }
        if (name != null) {
            img.setName(Texts.hasText(name) ? name.trim() : img.getCode());
        }
        if (Texts.hasText(imageUrl)) {
            img.setImageUrl(imageUrl.trim());
        }
        if (note != null) {
            img.setNote(note);
        }
        mapper.updateById(img);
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
}