package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.QsoLinkService;
import xyz.mlxkj.gbqlog.service.QsoService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class QsoController {

    private final QsoService qsoService;
    private final QsoLinkService qsoLinkService;

    @GetMapping("/logbooks/{logbookId}/qso")
    public ApiResponse<PageResult<QsoDtos.QsoView>> page(
            @PathVariable Long logbookId,
            @RequestParam(required = false) String callsign,
            @RequestParam(required = false) String band,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end,
            @RequestParam(required = false) String qslSent,
            @RequestParam(required = false) String qslRcvd,
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "time_desc") String sort,
            @RequestParam(required = false) Boolean hideCardSent) {
        QsoDtos.QsoFilter filter = new QsoDtos.QsoFilter(callsign, band, mode, start, end, qslSent,
                qslRcvd, operatorId, keyword, page, size, sort, hideCardSent);
        return ApiResponse.ok(qsoService.page(logbookId, filter, SecurityUtils.requireUser()));
    }

    /** 快速 QSO 预校验：DXCC/地区、DUPE、历史通联次数与最近一次通联。 */
    @GetMapping("/logbooks/{logbookId}/qso/precheck")
    public ApiResponse<QsoDtos.PrecheckResponse> precheck(
            @PathVariable Long logbookId,
            @RequestParam String callsign,
            @RequestParam(required = false) String band,
            @RequestParam(required = false) String mode) {
        return ApiResponse.ok(qsoService.precheck(logbookId, callsign, band, mode, SecurityUtils.requireUser()));
    }

    @PostMapping("/logbooks/{logbookId}/qso")
    public ApiResponse<QsoDtos.QsoView> create(@PathVariable Long logbookId,
                                               @Valid @RequestBody QsoDtos.QsoRequest req) {
        QsoDtos.QsoRequest fixed = new QsoDtos.QsoRequest(logbookId, req.stationId(), req.callsign(), req.mode(), req.qsoTimeUtc(),
                req.band(), req.freqMhz(), req.freqRxMhz(), req.submode(), req.rstSent(), req.rstRecv(),
                req.txPower(), req.rxPower(), req.grid(), req.lat(), req.lon(), req.qth(), req.name(),
                req.state(), req.cnty(), req.iota(), req.sotaRef(), req.potaRef(), req.wwffRef(),
                req.qslSent(), req.qslRcvd(), req.qslSentVia(), req.qslRcvdVia(), req.lotwSent(),
                req.lotwRcvd(), req.eqslSent(), req.eqslRcvd(), req.contestId(), req.srx(), req.stx(),
                req.propMode(), req.satName(), req.satMode(), req.rig(), req.antenna(),
                req.peerAntenna(), req.confirmSource(), req.deviceId(),
                req.email(), req.qslVia(), req.remark(), req.notes());
        return ApiResponse.ok(qsoService.create(fixed, SecurityUtils.requireUser()));
    }

    @GetMapping("/logbooks/{logbookId}/qso/export")
    public ResponseEntity<byte[]> exportCsv(
            @PathVariable Long logbookId,
            @RequestParam(required = false) String callsign,
            @RequestParam(required = false) String band,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end,
            @RequestParam(required = false) String qslSent,
            @RequestParam(required = false) String qslRcvd,
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "time_desc") String sort) {
        QsoDtos.QsoFilter filter = new QsoDtos.QsoFilter(callsign, band, mode, start, end, qslSent,
                qslRcvd, operatorId, keyword, 1, 100000, sort, null);
        byte[] data = qsoService.exportCsv(logbookId, filter, SecurityUtils.requireUser());
        String filename = "gbqlog-" + logbookId + "-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(data);
    }

    @GetMapping("/qso/{id}")
    public ApiResponse<QsoDtos.QsoView> get(@PathVariable Long id) {
        return ApiResponse.ok(qsoService.get(id, SecurityUtils.requireUser()));
    }

    @PutMapping("/qso/{id}")
    public ApiResponse<QsoDtos.QsoView> update(@PathVariable Long id, @Valid @RequestBody QsoDtos.QsoRequest req) {
        return ApiResponse.ok(qsoService.update(id, req, SecurityUtils.requireUser()));
    }

    @DeleteMapping("/qso/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        qsoService.delete(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    /** 这条 QSO 的两个公开链接：确认通联 / 卡片签收（两个独立页面，互不影响）。 */
    @GetMapping("/qso/{id}/public-links")
    public ApiResponse<Map<String, Object>> publicLinks(@PathVariable Long id) {
        return ApiResponse.ok(qsoLinkService.links(id, SecurityUtils.requireUser()));
    }

    /** 通联确认 / 卡片签收小程序码（body.kind = confirm | sign；需配置微信小程序 AppID/AppSecret）。 */
    @PostMapping("/qso/{id}/miniprogram-code")
    public ApiResponse<Map<String, Object>> miniProgramCode(@PathVariable Long id,
                                                            @RequestBody(required = false) Map<String, String> body) {
        String kind = body == null ? null : body.get("kind");
        return ApiResponse.ok(qsoLinkService.qsoMiniProgramCode(id, kind, SecurityUtils.requireUser()));
    }

    /** 把确认或签收链接发到对方邮箱（kind = confirm | sign）。 */
    @PostMapping("/qso/{id}/send-link")
    public ApiResponse<Map<String, Object>> sendLink(@PathVariable Long id,
                                                     @Valid @RequestBody QsoDtos.SendLinkRequest body) {
        return ApiResponse.ok(qsoLinkService.send(id, body, SecurityUtils.requireUser()));
    }
}
