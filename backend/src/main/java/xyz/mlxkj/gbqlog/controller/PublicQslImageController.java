package xyz.mlxkj.gbqlog.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * 本地 QSL 图片访问。文件名是随机 UUID，无法枚举；只允许图片扩展名，防止目录穿越。
 */
@RestController
public class PublicQslImageController {

    @Value("${gbqlog.upload-dir:/app/uploads}")
    private String uploadDir;

    @GetMapping("/api/public/qsl-image/{name}")
    public ResponseEntity<byte[]> image(@PathVariable String name) {
        if (name == null || !name.matches("[a-f0-9]{32}\\.(png|jpg|jpeg|webp|gif|img)")) {
            return ResponseEntity.notFound().build();
        }
        Path file = Paths.get(uploadDir, "qsl", name);
        if (!Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        try {
            byte[] data = Files.readAllBytes(file);
            MediaType type = switch (name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
                case "png" -> MediaType.IMAGE_PNG;
                case "jpg", "jpeg" -> MediaType.IMAGE_JPEG;
                case "webp" -> MediaType.parseMediaType("image/webp");
                case "gif" -> MediaType.IMAGE_GIF;
                default -> MediaType.APPLICATION_OCTET_STREAM;
            };
            return ResponseEntity.ok().contentType(type).body(data);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }
}