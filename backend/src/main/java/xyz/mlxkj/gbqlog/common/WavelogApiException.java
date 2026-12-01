package xyz.mlxkj.gbqlog.common;

import lombok.Getter;

/**
 * Wavelog 兼容 API 的业务异常。
 *
 * <p>与 {@link BizException} 分开，是因为兼容层的响应体必须<b>逐字</b>对齐 Wavelog：
 * {@code {"status":"failed","reason":"..."}} 加对应 HTTP 状态码，
 * 而不是本项目统一的 {@code {code,message}} 信封。第三方客户端只认前一种。</p>
 */
@Getter
public class WavelogApiException extends RuntimeException {

    private final int status;

    public WavelogApiException(int status, String reason) {
        super(reason);
        this.status = status;
    }
}
