package xyz.mlxkj.gbqlog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 首次安装向导的请求/响应结构。
 */
public final class SetupDtos {

    private SetupDtos() {
    }

    /** 创建管理员：向导第一步。 */
    public record InitializeRequest(
            @jakarta.validation.constraints.NotBlank(message = "用户名不能为空")
            @jakarta.validation.constraints.Size(min = 3, max = 32, message = "用户名长度 3-32 位")
            String username,
            @jakarta.validation.constraints.NotBlank(message = "密码不能为空")
            @jakarta.validation.constraints.Size(min = 8, message = "密码至少 8 位")
            String password,
            @jakarta.validation.constraints.Size(max = 32, message = "昵称过长")
            String nickname,
            @jakarta.validation.constraints.Email(message = "邮箱格式不正确")
            String email,
            boolean encrypted
    ) {
    }

    /** GET /api/setup/status 的响应。 */
    public record StatusResponse(
            boolean initialized,
            long userCount,
            String adminUsername
    ) {
    }

    /**
     * 环境自检的一条结果。
     *
     * @param blocking 为 true 时该项失败会挡住「继续」，false 只提示
     */
    public record CheckItem(
            String key,
            String label,
            boolean ok,
            boolean blocking,
            String detail
    ) {
    }

    /** GET /api/setup/checks 的响应：部署环境自检，供向导第一步展示。 */
    public record ChecksResponse(
            String version,
            String database,
            String schemaVersion,
            long userCount,
            boolean initialized,
            String publicBaseUrl,
            String timezone,
            long diskFreeMb,
            List<CheckItem> checks
    ) {
    }

    /** 向导第二步（可选）：一个实际操作员账户。 */
    public record OperatorSpec(
            @NotBlank(message = "用户名不能为空")
            @Size(min = 3, max = 32, message = "用户名长度 3-32 位")
            String username,
            @NotBlank(message = "密码不能为空")
            String password,
            @Size(max = 32, message = "昵称过长")
            String nickname,
            boolean encrypted
    ) {
    }

    /** POST /api/setup/operators 的请求。 */
    public record OperatorsRequest(
            @NotEmpty(message = "请至少填写一个操作员账户")
            @Valid
            List<OperatorSpec> operators
    ) {
    }

    /**
     * POST /api/setup/operators 的响应。
     *
     * <p>逐条创建，单条失败不打断其余账户，失败原因按「用户名: 原因」返回。</p>
     */
    public record OperatorsResult(
            int created,
            List<String> failures
    ) {
    }

    /** POST /api/setup/import-sql 的响应。 */
    public record ImportResult(
            long bytes,
            long millis,
            String message,
            String format,
            int statements,
            long qsoCount
    ) {
    }
}
