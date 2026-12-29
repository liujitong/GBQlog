package xyz.mlxkj.gbqlog.service;

import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.security.AuditRequestContext;
import xyz.mlxkj.gbqlog.security.AuthUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * 后台任务编排：数据更新 / LoTW 上传下载等耗时任务只在这里跑，
 * 前端拿到 jobId 后轮询，不再阻塞 HTTP 请求。
 *
 * <p>任务执行完统一写审计日志（含成功/失败与耗时），便于无人值守时追溯。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncJobService {

    @Data
    public static class Job {
        private Long id;
        private String type;
        private String status;
        private String message;
        private Map<String, Object> result;
        private Long userId;
        private String username;
        private String role;
        /** 触发任务时的客户端（Web / Android / 小程序等），后台线程沿用到任务审计。 */
        private String clientType;
        private String clientVersion;
        private LocalDateTime createdAt;
        private LocalDateTime startedAt;
        private LocalDateTime finishedAt;
    }

    private final AuditService auditService;
    private final AtomicLong seq = new AtomicLong();
    private final Map<Long, Job> jobs = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "gbqlog-job");
        t.setDaemon(true);
        return t;
    });

    public Job start(String type, AuthUser user, Supplier<Map<String, Object>> task) {
        Job job = new Job();
        job.setId(seq.incrementAndGet());
        job.setType(type);
        job.setStatus("PENDING");
        job.setUserId(user == null ? null : user.id());
        job.setUsername(user == null ? null : user.username());
        job.setRole(user == null ? null : user.role());
        job.setClientType(auditService.currentClientType());
        job.setClientVersion(auditService.currentClientVersion());
        job.setCreatedAt(LocalDateTime.now());
        jobs.put(job.getId(), job);
        cleanup();
        pool.submit(() -> run(job, task));
        return job;
    }

    private void run(Job job, Supplier<Map<String, Object>> task) {
        job.setStatus("RUNNING");
        job.setStartedAt(LocalDateTime.now());
        AuditRequestContext.setBackgroundClient(job.getClientType(), job.getClientVersion());
        audit(job, "JOB_START", "开始执行 " + job.getType());
        var previous = SecurityContextHolder.getContext().getAuthentication();
        if (job.getUserId() != null && job.getUsername() != null) {
            AuthUser principal = new AuthUser(job.getUserId(), job.getUsername(),
                    job.getRole() == null ? "OPERATOR" : job.getRole());
            var auth = new UsernamePasswordAuthenticationToken(principal, null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + principal.role())));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        try {
            Map<String, Object> result = task.get();
            job.setResult(result);
            job.setStatus("SUCCESS");
            job.setMessage("完成");
            audit(job, "JOB_SUCCESS", "完成 " + job.getType());
        } catch (Exception e) {
            job.setStatus("FAILED");
            job.setMessage(e.getMessage() == null ? e.toString() : e.getMessage());
            log.warn("后台任务 {} 失败", job.getType(), e);
            audit(job, "JOB_FAILED", "失败：" + job.getMessage());
        } finally {
            AuditRequestContext.clearBackgroundClient();
            job.setFinishedAt(LocalDateTime.now());
            if (previous == null) SecurityContextHolder.clearContext();
            else SecurityContextHolder.getContext().setAuthentication(previous);
        }
    }

    private void audit(Job job, String action, String detail) {
        try {
            if (job.getUserId() != null) {
                auditService.logAs(job.getUserId(), job.getUsername(), action, "job",
                        job.getId(), job.getType() + " · " + detail, job.getClientType(), job.getClientVersion());
            }
        } catch (Exception e) {
            log.warn("写任务审计失败：{}", e.getMessage());
        }
    }

    public Job get(Long id) {
        return jobs.get(id);
    }

    public List<Job> recent(int limit) {
        List<Job> list = new ArrayList<>(jobs.values());
        list.sort(Comparator.comparing(Job::getId).reversed());
        return list.subList(0, Math.min(Math.max(limit, 1), list.size()));
    }

    private void cleanup() {
        if (jobs.size() <= 200) {
            return;
        }
        jobs.entrySet().stream()
                .sorted(Comparator.comparingLong(Map.Entry::getKey))
                .limit(jobs.size() - 200)
                .forEach(e -> jobs.remove(e.getKey()));
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }
}
