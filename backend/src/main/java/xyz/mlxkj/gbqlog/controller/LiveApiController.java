package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.QsoService;

import java.util.Map;

/**
 * 面向记录软件（N1MM / WSJT-X / QLog 等）的实时写入接口。
 * 认证方式：Authorization: Bearer <JWT> 或 X-API-Token: gbq_xxx。
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LiveApiController {

    private final QsoService qsoService;

    @PostMapping("/qso")
    public ApiResponse<Map<String, Object>> push(@Valid @RequestBody QsoDtos.QsoRequest req) {
        QsoDtos.QsoView view = qsoService.create(req, SecurityUtils.requireUser());
        return ApiResponse.ok(Map.of("id", view.id(), "callsign", view.callsign(), "publicToken", view.publicToken()));
    }
}
