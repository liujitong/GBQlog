package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.QslImage;
import xyz.mlxkj.gbqlog.service.QslImageService;

import java.util.List;
import java.util.Map;

/** QSL 卡片图片库（老版本「QSL 卡片管理」）。读对所有登录用户开放，改动仅管理员。 */
@RestController
@RequestMapping("/api/qsl-images")
@RequiredArgsConstructor
public class QslImageController {

    private final QslImageService service;

    @GetMapping
    public ApiResponse<List<QslImage>> list(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(service.list(keyword));
    }

    @GetMapping("/by-code/{code}")
    public ApiResponse<QslImage> byCode(@PathVariable String code) {
        return ApiResponse.ok(service.byCode(code));
    }

    @PostMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<QslImage> create(@RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.create(body.get("code"), body.get("name"),
                body.get("imageUrl"), body.get("note")));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<QslImage> update(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.update(id, body.get("code"), body.get("name"),
                body.get("imageUrl"), body.get("note")));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }
}