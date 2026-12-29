package xyz.mlxkj.gbqlog.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import xyz.mlxkj.gbqlog.security.JwtAuthFilter;

import java.util.List;

@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final CorsOrigins corsOrigins;

    /** 仅当显式开启 H2 控制台（开发环境）时才放行；生产默认关闭，避免匿名访问数据库控制台。 */
    @Value("${spring.h2.console.enabled:false}")
    private boolean h2ConsoleEnabled;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.frameOptions(f -> f.sameOrigin()))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                            .requestMatchers(
                                    "/api/auth/**",
                                    "/api/public/**",
                                    // 公开元数据白名单：/api/meta/update 不在其中，必须登录后调用
                                    "/api/meta/config",
                                    "/api/meta/site",
                                    "/api/meta/spots",
                                    "/api/meta/satellites",
                                    "/api/meta/bands",
                                    "/api/meta/modes",
                                    "/api/meta/stats",
                                    "/api/meta/wavelog-api",
                                    // 首次安装向导：status 探测 + 创建第一个管理员（初始化完成后由控制器收紧）
                                    "/api/setup/status",
                                    "/api/setup/checks",
                                    "/api/setup/initialize",
                                    // Wavelog 兼容 API：鉴权走自己的 API Key，不经过 JWT
                                    "/index.php/api/**",
                                    "/wavelog/api/**",
                                    "/api/v2/**",
                                    "/v3/api-docs/**",
                                    "/swagger-ui/**",
                                    "/swagger-ui.html",
                                    "/actuator/health"
                            ).permitAll();
                    if (h2ConsoleEnabled) {
                        auth.requestMatchers("/h2-console/**").permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> {
                            response.setStatus(401);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding("UTF-8");
                            response.getWriter().write("{\"code\":401,\"message\":\"请先登录\"}");
                        })
                        .accessDeniedHandler((request, response, ex) -> {
                            response.setStatus(403);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding("UTF-8");
                            response.getWriter().write("{\"code\":403,\"message\":\"没有权限\"}");
                        }))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsOrigins.allowed());
        // 本地回环地址不限制端口：开发者常换端口（5173/8088/4173…），
        // 也用 localhost / 127.0.0.1 混着访问，逐个写死很容易踩 "Invalid CORS request"。
        config.setAllowedOriginPatterns(corsOrigins.loopbackPatterns());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("Content-Disposition"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        // Wavelog 兼容 API 是给第三方网页客户端（如 wrapped.ham.moe）直接调用的。
        // 这些接口用 API Key 鉴权，不依赖 Cookie，因此允许任意 Origin，但不能带凭据。
        CorsConfiguration wavelog = new CorsConfiguration();
        wavelog.setAllowedOriginPatterns(List.of("*"));
        wavelog.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        wavelog.setAllowedHeaders(List.of("*"));
        wavelog.setExposedHeaders(List.of("Content-Disposition"));
        wavelog.setAllowCredentials(false);
        wavelog.setMaxAge(3600L);
        // 不能用 UrlBasedCorsConfigurationSource：/** 和具体路径同时命中时，
        // Map 的遍历顺序不保证具体路径优先，可能继续用严格名单拒绝第三方调用。
        return request -> {
            String path = request.getRequestURI();
            String context = request.getContextPath();
            if (context != null && !context.isEmpty() && path.startsWith(context)) {
                path = path.substring(context.length());
            }
            return path.startsWith("/index.php/api/") || path.startsWith("/wavelog/api/")
                    || path.startsWith("/api/v2")
                    ? wavelog : config;
        };
    }

    /*
     * 允许来源的判定已抽到 CorsOrigins（与 CorsRejectLogger 共用同一份规则）：
     * 配置列表 + public-base-url 的 origin + 本地回环任意端口。
     * 生产是同源部署，但浏览器对 POST 仍会发 Origin，不并入就会报 "Invalid CORS request"。
     */
}
