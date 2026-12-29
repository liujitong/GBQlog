package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.service.MiniProgramCodeService;
import xyz.mlxkj.gbqlog.service.PublicCardService;
import xyz.mlxkj.gbqlog.service.PublicLogService;
import xyz.mlxkj.gbqlog.service.QsoService;

import java.util.List;
import java.util.Map;

/**
 * 公开页面接口：对方台站通过带签名的一次性链接完成两件不同的事
 * —— ① 确认通联是否真实发生；② 签收实寄卡片。二者独立，互不替代。
 *
 * <p>另外提供「公开日志簿」的免登录浏览（对应老版本首页的通联列表），
 * 只暴露被显式设为 PUBLIC 的日志簿，字段经过脱敏。
 */
@RestController
@RequestMapping("/api/public")
@RequiredArgsConstructor
public class PublicController {

    private final QsoService qsoService;
    private final PublicLogService publicLogService;
    private final PublicCardService publicCardService;
    private final MiniProgramCodeService miniProgramCodeService;

    @GetMapping("/qso/{token}")
    public ApiResponse<Map<String, Object>> qso(@PathVariable String token) {
        return ApiResponse.ok(qsoService.publicView(token));
    }

    /** 确认通联（可回填对方天馈、RST、是否需要卡片） */
    @PostMapping("/qso/{token}/confirm")
    public ApiResponse<Void> confirm(@PathVariable String token,
                                     @RequestBody QsoDtos.PublicConfirmRequest body) {
        qsoService.confirmPublic(token, body);
        return ApiResponse.ok();
    }

    /** 签收卡片（确认收到实寄卡片） */
    @PostMapping("/qso/{token}/sign")
    public ApiResponse<Void> sign(@PathVariable String token,
                                  @RequestBody(required = false) QsoDtos.PublicSignRequest body) {
        qsoService.signPublic(token, body == null ? new QsoDtos.PublicSignRequest(null, null, null) : body);
        return ApiResponse.ok();
    }

    /** 把本台通信地址发到访客邮箱（老版本 getAddressEmail 的等价能力，收紧了凭据与频率） */
    @PostMapping("/qso/{token}/address-mail")
    public ApiResponse<Map<String, Object>> addressMail(@PathVariable String token,
                                                        @RequestBody(required = false) QsoDtos.AddressMailRequest body) {
        return ApiResponse.ok(publicLogService.sendAddress(token, body == null ? null : body.email(), body == null ? "zh" : body.lang()));
    }

    // ---------- 卡片签收（链接绑定 qsl_card，不绑定 QSO） ----------

    @GetMapping("/card/{token}")
    public ApiResponse<Map<String, Object>> card(@PathVariable String token) {
        return ApiResponse.ok(publicCardService.view(token));
    }

    @PostMapping("/card/{token}/sign")
    public ApiResponse<Void> signCard(@PathVariable String token,
                                      @RequestBody(required = false) Map<String, String> body) {
        publicCardService.sign(token,
                body == null ? null : body.get("callsign"),
                body == null ? null : body.get("qslVia"),
                body == null ? null : body.get("note"));
        return ApiResponse.ok();
    }

    // ---------- 微信小程序码 scene 解析 ----------

    /** 小程序 gateway 页用：把小程序码 scene 短码解析为确认 / 签收页路由。 */
    @GetMapping("/mp/resolve")
    public ApiResponse<Map<String, Object>> resolveMiniProgramScene(@RequestParam String scene) {
        return ApiResponse.ok(miniProgramCodeService.resolve(scene));
    }

    // ---------- 公开日志簿（免登录浏览） ----------

    @GetMapping("/logbooks")
    public ApiResponse<List<Map<String, Object>>> logbooks() {
        return ApiResponse.ok(publicLogService.listPublicLogbooks());
    }

    @GetMapping("/logbooks/{id}/cards")
    public ApiResponse<Map<String, Object>> logbookCards(@PathVariable Long id) {
        return ApiResponse.ok(publicLogService.cards(id));
    }

    @GetMapping("/logbooks/{id}/qso")
    public ApiResponse<Map<String, Object>> logbookQso(
            @PathVariable Long id,
            @RequestParam(required = false) String callsign,
            @RequestParam(required = false) String band,
            @RequestParam(required = false) String mode,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "30") int size) {
        return ApiResponse.ok(publicLogService.page(id, callsign, band, mode, page, size));
    }
}
