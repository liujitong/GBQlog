package xyz.mlxkj.gbqlog.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 把「CORS 被拒」这件事说出来。
 *
 * <p>Spring 的 {@code DefaultCorsProcessor} 拒绝时只回一行纯文本 {@code Invalid CORS request}，
 * 后端日志里一个字都没有；前端 axios 把它当成普通错误，用户只看到
 * 「Request failed with status code 403」。排查要点全在部署参数上，看不到就很难想到。</p>
 *
 * <p>本过滤器只做一件事：发现「带了 Origin 但不在白名单」时打一条 WARN，
 * 说清是哪一条规则挡住了、该改哪个环境变量。请求本身照旧交给后面的 CORS 处理器拒绝，
 * 不改变任何行为。同一个 Origin 只在首次出现时记录，避免刷屏。</p>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class CorsRejectLogger extends OncePerRequestFilter {

    private final CorsOrigins corsOrigins;

    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        String path = request.getRequestURI();
        boolean thirdPartyApi = path != null
                && (path.startsWith("/index.php/api/") || path.startsWith("/wavelog/api/"));
        if (!thirdPartyApi && origin != null && !origin.isBlank()
                && !corsOrigins.isAllowed(origin) && warned.add(origin)) {
            log.warn("CORS 拒绝了来源 {}（{} {}）。浏览器随后会看到 \"Invalid CORS request\" / "
                            + "\"Request failed with status code 403\"。把该地址加入环境变量 "
                            + "GBQLOG_CORS_ORIGINS（逗号分隔），或把 GBQLOG_PUBLIC_URL 设成它，"
                            + "重启后生效。当前允许：{}",
                    origin, request.getMethod(), request.getRequestURI(), corsOrigins.allowed());
        }
        chain.doFilter(request, response);
    }
}
