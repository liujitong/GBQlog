package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.FrequencyPreset;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.FrequencyService;

import java.util.List;

@RestController
@RequestMapping("/api/frequency-presets")
@RequiredArgsConstructor
public class FrequencyController {

    private final FrequencyService frequencyService;

    @GetMapping
    public ApiResponse<List<FrequencyPreset>> list() {
        return ApiResponse.ok(frequencyService.list(SecurityUtils.requireUser()));
    }

    @PostMapping
    public ApiResponse<FrequencyPreset> create(@Valid @RequestBody DomainDtos.FrequencyRequest req) {
        return ApiResponse.ok(frequencyService.create(req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}")
    public ApiResponse<FrequencyPreset> update(@PathVariable Long id, @Valid @RequestBody DomainDtos.FrequencyRequest req) {
        return ApiResponse.ok(frequencyService.update(id, req, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        frequencyService.delete(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }
}
