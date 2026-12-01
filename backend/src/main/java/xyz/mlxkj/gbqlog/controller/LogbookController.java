package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.LogbookService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/logbooks")
@RequiredArgsConstructor
public class LogbookController {

    private final LogbookService logbookService;

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> mine() {
        return ApiResponse.ok(logbookService.listMine(SecurityUtils.requireUser()));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
        return ApiResponse.ok(logbookService.detail(id, SecurityUtils.requireUser()));
    }

    @PostMapping
    public ApiResponse<Logbook> create(@Valid @RequestBody DomainDtos.LogbookRequest req) {
        return ApiResponse.ok(logbookService.create(req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}")
    public ApiResponse<Logbook> update(@PathVariable Long id, @Valid @RequestBody DomainDtos.LogbookRequest req) {
        return ApiResponse.ok(logbookService.update(id, req, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id,
                                    @RequestParam(defaultValue = "false") boolean force) {
        logbookService.delete(id, SecurityUtils.requireUser(), force);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/members")
    public ApiResponse<List<Map<String, Object>>> members(@PathVariable Long id) {
        return ApiResponse.ok(logbookService.members(id, SecurityUtils.requireUser()));
    }

    @PostMapping("/{id}/members")
    public ApiResponse<Void> addMember(@PathVariable Long id, @Valid @RequestBody DomainDtos.MemberRequest req) {
        logbookService.addMember(id, req, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ApiResponse<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        logbookService.removeMember(id, userId, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @GetMapping("/user-search")
    public ApiResponse<List<Map<String, Object>>> searchUsers(@RequestParam String keyword) {
        return ApiResponse.ok(logbookService.searchUsers(keyword));
    }
}
