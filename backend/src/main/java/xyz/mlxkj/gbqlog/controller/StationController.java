package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.StationService;

import java.util.List;

@RestController
@RequestMapping("/api/stations")
@RequiredArgsConstructor
public class StationController {

    private final StationService stationService;

    @GetMapping
    public ApiResponse<List<Station>> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return ApiResponse.ok(stationService.list(SecurityUtils.requireUser(), includeArchived));
    }

    @GetMapping("/{id}")
    public ApiResponse<Station> get(@PathVariable Long id) {
        return ApiResponse.ok(stationService.get(id, SecurityUtils.requireUser()));
    }

    @PostMapping
    public ApiResponse<Station> create(@Valid @RequestBody DomainDtos.StationRequest req) {
        return ApiResponse.ok(stationService.create(req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}")
    public ApiResponse<Station> update(@PathVariable Long id, @Valid @RequestBody DomainDtos.StationRequest req) {
        return ApiResponse.ok(stationService.update(id, req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}/archive")
    public ApiResponse<Station> archive(@PathVariable Long id,
                                        @RequestParam(defaultValue = "true") boolean archived) {
        return ApiResponse.ok(stationService.setArchived(id, archived, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        stationService.delete(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }
}
