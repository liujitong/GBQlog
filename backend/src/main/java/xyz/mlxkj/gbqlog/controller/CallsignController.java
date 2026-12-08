package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.CallsignService;

import java.util.List;

/**
 * 呼号所有权。
 *
 * <p>没有申请/审核流程——GBQlog 是单呼号独立使用的系统，
 * 系统管理员就是这个呼号的所有者，呼号由管理员事先配置。</p>
 */
@RestController
@RequestMapping("/api/callsigns")
@RequiredArgsConstructor
public class CallsignController {

    private final CallsignService callsignService;

    /** 我的呼号；系统管理员返回全部呼号（含归属账号）。 */
    @GetMapping
    public ApiResponse<List<Callsign>> mine() {
        AuthUser user = SecurityUtils.requireUser();
        if (user.isAdmin()) {
            return ApiResponse.ok(callsignService.listAll());
        }
        return ApiResponse.ok(callsignService.listMine(user.id()));
    }

    @PostMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<Callsign> create(@Valid @RequestBody DomainDtos.CallsignRequest req) {
        return ApiResponse.ok(callsignService.create(req, SecurityUtils.requireUser()));
    }

    /**
     * 呼号归属转移（换绑）：呼号、台站、日志簿成员在一个事务里一起转给新账号。
     *
     * <p>只有系统管理员可以调用；未带管理员权限返回 403。</p>
     */
    @PutMapping("/{id}/transfer")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<Callsign> transfer(@PathVariable Long id,
                                          @Valid @RequestBody DomainDtos.CallsignTransferRequest req) {
        return ApiResponse.ok(callsignService.transfer(id, req.userId(), SecurityUtils.requireUser()));
    }

    /** 维护呼号级 QSL 通信地址（该呼号所有台站共用）。 */
    @PutMapping("/{id}/qsl-address")
    public ApiResponse<Callsign> updateQslAddress(@PathVariable Long id,
                                                  @RequestBody DomainDtos.CallsignAddressRequest req) {
        return ApiResponse.ok(callsignService.updateQslAddress(id, req, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        callsignService.deleteMine(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }
}
