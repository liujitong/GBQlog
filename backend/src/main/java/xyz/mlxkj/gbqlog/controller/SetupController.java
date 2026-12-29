package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.dto.SetupDtos;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.SetupService;

/**
 * 首次安装向导。
 *
 * <p>status / initialize 匿名可用（初始化完成后 initialize 会拒绝重复调用）；
 * import-sql 需要系统管理员——向导在第一步创建管理员后会自动拿到登录态。</p>
 */
@RestController
@RequestMapping("/api/setup")
@RequiredArgsConstructor
@Validated
public class SetupController {

    private final SetupService setupService;

    @GetMapping("/status")
    public ApiResponse<SetupDtos.StatusResponse> status() {
        SetupDtos.StatusResponse st = setupService.status();
        // 初始化完成后不再向匿名访客暴露管理员用户名
        if (st.initialized()) {
            return ApiResponse.ok(new SetupDtos.StatusResponse(true, st.userCount(), null));
        }
        return ApiResponse.ok(st);
    }

    @PostMapping("/initialize")
    public ApiResponse<?> initialize(@Validated @RequestBody SetupDtos.InitializeRequest req) {
        return ApiResponse.ok(setupService.initialize(req));
    }

    /** 环境自检：仅首次安装向导阶段匿名可用；初始化完成后必须由系统管理员登录访问。 */
    @GetMapping("/checks")
    public ApiResponse<SetupDtos.ChecksResponse> checks() {
        if (setupService.status().initialized()) {
            AuthUser user = SecurityUtils.currentUser();
            if (user == null || !user.isAdmin()) {
                throw BizException.forbidden("系统已初始化，环境自检仅系统管理员可见");
            }
        }
        return ApiResponse.ok(setupService.checks());
    }

    /** 向导第二步（可选）：批量创建实际操作员账户。 */
    @PostMapping("/operators")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<SetupDtos.OperatorsResult> operators(
            @Validated @RequestBody SetupDtos.OperatorsRequest req) {
        return ApiResponse.ok(setupService.createOperators(req.operators()));
    }

    @PostMapping(value = "/import-sql", consumes = "multipart/form-data")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<SetupDtos.ImportResult> importSql(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(setupService.importSql(file));
    }

    /**
     * 老版本（hamlogbook，Spring Boot 2 那套）整库导入。
     *
     * <p>与 {@code import-sql} 的区别：那个吃「新 schema 的 mysqldump / 交付数据包」，
     * 这个吃老库原始的 {@code log} / {@code station} / {@code mail} 结构，
     * 需要指定一个已登记的本台呼号。</p>
     */
    @PostMapping(value = "/import-legacy", consumes = "multipart/form-data")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<java.util.Map<String, Object>> importLegacy(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "callsign", required = false) String callsign,
            @RequestParam(value = "suffixStations", required = false) String suffixStations) {
        return ApiResponse.ok(setupService.importLegacy(file, callsign, suffixStations,
                xyz.mlxkj.gbqlog.security.SecurityUtils.requireUser()));
    }
}
