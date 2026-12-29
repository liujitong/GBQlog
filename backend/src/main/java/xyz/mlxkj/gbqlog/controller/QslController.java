package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.domain.entity.CardExchange;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.QsoLinkService;
import xyz.mlxkj.gbqlog.service.QslService;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class QslController {

    private final QslService qslService;
    private final QsoLinkService qsoLinkService;

    @GetMapping("/logbooks/{logbookId}/qsl")
    public ApiResponse<PageResult<QslCard>> page(@PathVariable Long logbookId,
                                                 @RequestParam(required = false) String direction,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(defaultValue = "false") boolean unbound,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(qslService.page(logbookId, direction, status, keyword, unbound, page, size,
                SecurityUtils.requireUser()));
    }

    @PostMapping("/qsl")
    public ApiResponse<QslCard> create(@Valid @RequestBody DomainDtos.QslRequest req) {
        return ApiResponse.ok(qslService.create(req, SecurityUtils.requireUser()));
    }

    @PostMapping("/qsl/{id}/action")
    public ApiResponse<QslCard> action(@PathVariable Long id, @RequestBody DomainDtos.QslActionRequest req) {
        return ApiResponse.ok(qslService.action(id, req, SecurityUtils.requireUser()));
    }

    @PostMapping("/qsl/bulk")
    public ApiResponse<java.util.Map<String, Object>> bulk(@RequestBody DomainDtos.QslBulkRequest req) {
        return ApiResponse.ok(qslService.bulk(req, SecurityUtils.requireUser()));
    }

    /** 卡面巡检清单：卡面缺失 / 卡面失效。 */
    @GetMapping("/qsl/face-issues")
    public ApiResponse<List<java.util.Map<String, Object>>> faceIssues() {
        return ApiResponse.ok(qslService.faceIssues(SecurityUtils.requireUser()));
    }

    /** 逐条补卡面：实体卡传 imageCode；电子卡传 eqslTemplateId（或已有 imageUrl）。 */
    @PostMapping("/qsl/{id}/face")
    public ApiResponse<QslCard> repairFace(@PathVariable Long id,
                                           @RequestBody DomainDtos.QslFaceRequest req) {
        return ApiResponse.ok(qslService.repairFace(id, req, SecurityUtils.requireUser()));
    }

    /** 重新上传卡面（管理员/卡片维护人）；物理卡会更新图片库。 */
    @PostMapping(value = "/qsl/{id}/face/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QslCard> uploadFace(@PathVariable Long id,
                                           @RequestPart("file") MultipartFile file) {
        return ApiResponse.ok(qslService.uploadFace(id, file, SecurityUtils.requireUser()));
    }

    /** 管理员手动重试遗留外链迁移；正常启动时也会自动尝试一次。 */
    @PostMapping("/admin/qsl-face/migrate-legacy")
    public ApiResponse<java.util.Map<String, Object>> migrateLegacyFaces() {
        return ApiResponse.ok(qslService.migrateLegacyFaces(SecurityUtils.requireUser()));
    }

    @DeleteMapping("/qsl/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        qslService.delete(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    /** 卡片签收链接（主键是 qsl_card，可支持无 QSO 的 eyeball 卡片）。 */
    @GetMapping("/qsl/{id}/public-link")
    public ApiResponse<java.util.Map<String, Object>> cardPublicLink(@PathVariable Long id) {
        return ApiResponse.ok(qsoLinkService.cardLink(id, SecurityUtils.requireUser()));
    }

    /** 卡片签收小程序码（需配置微信小程序 AppID/AppSecret）。 */
    @PostMapping("/qsl/{id}/miniprogram-code")
    public ApiResponse<java.util.Map<String, Object>> cardMiniProgramCode(@PathVariable Long id) {
        return ApiResponse.ok(qsoLinkService.cardMiniProgramCode(id, SecurityUtils.requireUser()));
    }

    @PostMapping("/qsl/{id}/send-sign-link")
    public ApiResponse<java.util.Map<String, Object>> sendCardSignLink(
            @PathVariable Long id, @RequestBody QsoDtos.SendLinkRequest req) {
        return ApiResponse.ok(qsoLinkService.sendCardSign(id, req, SecurityUtils.requireUser()));
    }

    /** 收卡管理：直接分页读取 QSO 的 QSL 收卡字段。 */
    @GetMapping("/logbooks/{logbookId}/qsl-received")
    public ApiResponse<java.util.Map<String, Object>> receivedPage(
            @PathVariable Long logbookId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(qslService.receivedPage(logbookId, status, keyword, page, size,
                SecurityUtils.requireUser()));
    }

    /** 收卡管理：标记收到/撤销收到，写回 QSO（并同步关联 IN 卡）。 */
    @PutMapping("/qso/{id}/qsl-received")
    public ApiResponse<java.util.Map<String, Object>> updateReceived(
            @PathVariable Long id, @RequestBody DomainDtos.QslReceivedRequest req) {
        return ApiResponse.ok(qslService.updateReceived(id, req, SecurityUtils.requireUser()));
    }

    /**
     * 收发往来账：只读。卡片创建/寄出/收到/删除时由后端自动重算，
     * 前端不再提供手工「记录/更新」。
     */
    @GetMapping("/logbooks/{logbookId}/card-exchange")
    public ApiResponse<PageResult<CardExchange>> exchange(@PathVariable Long logbookId,
                                                          @RequestParam(required = false) String keyword,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(qslService.listExchange(logbookId, keyword, page, size,
                SecurityUtils.requireUser()));
    }
}
