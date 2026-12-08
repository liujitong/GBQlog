package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.EqslTemplate;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.QslEmailService;

import java.util.List;
import java.util.Map;

/** 邮件发送电子 QSL：图片模板、背景上传、发送。 */
@RestController
@RequestMapping("/api/qsl-email")
@RequiredArgsConstructor
public class QslEmailController {

    private final QslEmailService service;

    @GetMapping("/templates")
    public ApiResponse<List<EqslTemplate>> templates() {
        return ApiResponse.ok(service.templates(SecurityUtils.requireUser()));
    }

    @PostMapping("/templates")
    public ApiResponse<EqslTemplate> createTemplate(@RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.saveTemplate(null, body, SecurityUtils.requireUser()));
    }

    @PutMapping("/templates/{id}")
    public ApiResponse<EqslTemplate> updateTemplate(@PathVariable Long id,
                                                    @RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.saveTemplate(id, body, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/templates/{id}")
    public ApiResponse<Void> deleteTemplate(@PathVariable Long id) {
        service.deleteTemplate(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<String> upload(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(service.uploadBackground(file));
    }

    @PostMapping("/send")
    public ApiResponse<Map<String, Object>> send(@RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.send(body, SecurityUtils.requireUser()));
    }
}