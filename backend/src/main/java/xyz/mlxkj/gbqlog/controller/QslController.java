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
