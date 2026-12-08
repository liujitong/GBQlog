package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.Device;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.DeviceService;

import java.util.List;

@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceService deviceService;

    @GetMapping
    public ApiResponse<List<Device>> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return ApiResponse.ok(deviceService.list(SecurityUtils.requireUser(), includeArchived));
    }

    @PostMapping
    public ApiResponse<Device> create(@Valid @RequestBody DomainDtos.DeviceRequest req) {
        return ApiResponse.ok(deviceService.create(req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}")
    public ApiResponse<Device> update(@PathVariable Long id, @Valid @RequestBody DomainDtos.DeviceRequest req) {
        return ApiResponse.ok(deviceService.update(id, req, SecurityUtils.requireUser()));
    }

    @PutMapping("/{id}/archive")
    public ApiResponse<Device> archive(@PathVariable Long id,
                                       @RequestParam(defaultValue = "true") boolean archived) {
        return ApiResponse.ok(deviceService.setArchived(id, archived, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        deviceService.delete(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }
}
