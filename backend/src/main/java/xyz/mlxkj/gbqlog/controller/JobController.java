package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.AsyncJobService;

import java.util.List;

/** 当前用户的后台任务状态（LoTW 上传/下载、数据更新等）。 */
@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
public class JobController {

    private final AsyncJobService jobs;

    @GetMapping("/{id}")
    public ApiResponse<AsyncJobService.Job> get(@PathVariable Long id) {
        AuthUser user = SecurityUtils.requireUser();
        AsyncJobService.Job job = jobs.get(id);
        if (job == null || (!user.isAdmin() && !user.id().equals(job.getUserId()))) {
            throw xyz.mlxkj.gbqlog.common.BizException.notFound("任务");
        }
        return ApiResponse.ok(job);
    }

    @GetMapping
    public ApiResponse<List<AsyncJobService.Job>> recent(@RequestParam(defaultValue = "20") int limit) {
        AuthUser user = SecurityUtils.requireUser();
        List<AsyncJobService.Job> list = jobs.recent(limit);
        if (!user.isAdmin()) {
            list = list.stream().filter(j -> user.id().equals(j.getUserId())).toList();
        }
        return ApiResponse.ok(list);
    }
}