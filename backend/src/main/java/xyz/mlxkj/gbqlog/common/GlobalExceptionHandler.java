package xyz.mlxkj.gbqlog.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final ObjectMapper JSON = new ObjectMapper();

    @ExceptionHandler(BizException.class)
    public ApiResponse<Void> handleBiz(BizException e) {
        return ApiResponse.error(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ApiResponse<Void> handleValidation(MethodArgumentNotValidException e) {
        // 只回给用户看得懂的文案，不再拼 "newPassword: xxx" 这种字段名前缀
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getDefaultMessage() == null ? f.getField() + " 不合法" : f.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("；"));
        return ApiResponse.error(400, msg.isEmpty() ? "参数校验失败" : msg);
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ApiResponse<Void> handleDenied(AccessDeniedException e) {
        return ApiResponse.error(403, "没有权限执行该操作");
    }

    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiResponse<Void> handleAuth(AuthenticationException e) {
        return ApiResponse.error(401, "登录状态已失效，请重新登录");
    }

    /**
     * 框架级 4xx：方法不支持、媒体类型不支持、缺参数、参数类型不对。
     *
     * <p><b>为什么专门挑出来</b>：下面 {@link #handleOther} 的约定是「HTTP 200 + 响应体 code」
     * —— 那是给自家前端用的。但 Wavelog 兼容接口的客户端（WLGate、N1MM、定时脚本）
     * <b>只看 HTTP 状态码</b>：{@code PUT /index.php/api/qso} 若被包成 200，
     * 它们会认为"修改已生效"，实际上什么都没发生。</p>
     *
     * <p>对兼容路径（{@code /index.php/api}、{@code /wavelog/api}、{@code /api/v2}）
     * 返回真实状态码与 Wavelog 形状的错误体；其余接口保持原来的 200 + code 行为不变。</p>
     */
    @ExceptionHandler({
            HttpRequestMethodNotSupportedException.class,
            HttpMediaTypeNotSupportedException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<?> handleFramework(Exception e, HttpServletRequest request) {
        if (isWavelogRequest(request)) {
            HttpStatus status;
            String code;
            String message;
            if (e instanceof HttpRequestMethodNotSupportedException notSupported) {
                status = HttpStatus.METHOD_NOT_ALLOWED;
                code = "method_not_allowed";
                message = "HTTP method " + notSupported.getMethod() + " is not supported for this endpoint";
            } else if (e instanceof HttpMediaTypeNotSupportedException notSupported) {
                status = HttpStatus.UNSUPPORTED_MEDIA_TYPE;
                code = "unsupported_media_type";
                message = "Content-Type '" + (notSupported.getContentType() == null
                        ? "unknown" : notSupported.getContentType())
                        + "' is not supported; use application/json or application/x-www-form-urlencoded";
            } else if (e instanceof MissingServletRequestParameterException missing) {
                status = HttpStatus.BAD_REQUEST;
                code = "validation_error";
                message = "Missing required parameter: " + missing.getParameterName();
            } else {
                status = HttpStatus.BAD_REQUEST;
                code = "validation_error";
                message = "Parameter '" + ((MethodArgumentTypeMismatchException) e).getName()
                        + "' has an invalid value";
            }
            return wavelogError(request, status, code, message);
        }
        // 非兼容路径：这几类都是「调用方传错了」，不是服务端故障。
        // 以前统一包成 HTTP 200 + code 500「服务器内部错误：类名」，用户照着报错
        // 既不知道该改哪个字段，也分不清是自己的问题还是服务挂了。
        log.warn("参数/请求格式不合法：{} {} -> {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        HttpStatus status;
        String message;
        if (e instanceof MethodArgumentTypeMismatchException mismatch) {
            status = HttpStatus.BAD_REQUEST;
            message = "参数 " + mismatch.getName() + " 的值「" + mismatch.getValue() + "」格式不正确，应为"
                    + typeName(mismatch.getRequiredType());
        } else if (e instanceof MissingServletRequestParameterException missing) {
            status = HttpStatus.BAD_REQUEST;
            message = "缺少必填参数 " + missing.getParameterName();
        } else if (e instanceof HttpMediaTypeNotSupportedException) {
            status = HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            message = "请求体格式不受支持，请使用 JSON 或 multipart/form-data";
        } else {
            status = HttpStatus.METHOD_NOT_ALLOWED;
            message = "该接口不支持 " + request.getMethod() + " 方法";
        }
        return ResponseEntity.status(status).body(ApiResponse.error(status.value(), message));
    }

    /** 把 Java 类型翻译成用户看得懂的说法，用在参数类型不匹配的提示里。 */
    private static String typeName(Class<?> type) {
        if (type == null) {
            return "正确格式";
        }
        if (type == java.math.BigDecimal.class || type == Double.class || type == Float.class
                || type == java.math.BigInteger.class) {
            return "数字";
        }
        if (type == Long.class || type == Integer.class || type == Short.class) {
            return "整数";
        }
        if (type == Boolean.class) {
            return "布尔值（true/false）";
        }
        if (java.time.LocalDateTime.class.isAssignableFrom(type) || java.time.LocalDate.class.isAssignableFrom(type)) {
            return "日期时间（ISO-8601，如 2026-10-24T08:00:00）";
        }
        return type.getSimpleName();
    }

    /**
     * 路径不存在：404，而不是被兜底成「服务器内部错误」。
     *
     * <p>典型场景：接口已下线（如 1.7.0 移除的 {@code /api/admin/migration/*}）或调用方拼错了路径。
     * 之前走 {@link #handleOther}，前端看到的是 HTTP 200 + {@code code:500}，
     * 排查时容易被误判成服务端故障。</p>
     */
    @ExceptionHandler({
            NoResourceFoundException.class,
            NoHandlerFoundException.class
    })
    public Object handleNotFound(Exception e, HttpServletRequest request) {
        String path = request.getRequestURI();
        if (isWavelogRequest(request)) {
            return wavelogError(request, HttpStatus.NOT_FOUND, "not_found", "No such endpoint: " + path);
        }
        log.warn("接口不存在：{} {}", request.getMethod(), path);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.error(404, "接口不存在：" + request.getMethod() + " " + path));
    }

    @ExceptionHandler(Exception.class)
    public Object handleOther(Exception e, HttpServletRequest request) {
        if (isWavelogRequest(request)) {
            // 兼容路径上宁可给 500 也不能给 200：客户端据此判断要不要重传
            log.error("Wavelog 兼容接口未捕获异常：{} {}", request.getMethod(), request.getRequestURI(), e);
            return wavelogError(request, HttpStatus.INTERNAL_SERVER_ERROR,
                    "internal_error", "Internal server error");
        }
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), e);
        return ApiResponse.error(500, "服务器内部错误：" + e.getClass().getSimpleName());
    }

    // ==================================================================
    // Wavelog 兼容接口的错误形状
    // ==================================================================

    private static boolean isWavelogRequest(HttpServletRequest request) {
        String uri = request == null ? null : request.getRequestURI();
        return uri != null
                && (uri.startsWith("/index.php/api")
                || uri.startsWith("/wavelog/api")
                || uri.startsWith("/api/v2"));
    }

    /** v1 用 {@code {"status","reason"}}，v2 用 {@code {"error":{"code","message"}}} —— 各自客户端的解析约定。 */
    private static ResponseEntity<String> wavelogError(HttpServletRequest request,
                                                       HttpStatus status,
                                                       String code,
                                                       String message) {
        boolean v2 = request.getRequestURI().contains("/v2");
        Map<String, Object> out = new LinkedHashMap<>();
        if (v2) {
            Map<String, Object> inner = new LinkedHashMap<>();
            inner.put("code", code);
            inner.put("message", message);
            out.put("error", inner);
        } else {
            out.put("status", "failed");
            out.put("reason", message);
        }
        String body;
        try {
            body = JSON.writeValueAsString(out);
        } catch (JsonProcessingException ex) {
            body = "{\"status\":\"failed\",\"reason\":\"internal error\"}";
        }
        return ResponseEntity.status(status)
                .header("Content-Type", "application/json;charset=UTF-8")
                .body(body);
    }
}
