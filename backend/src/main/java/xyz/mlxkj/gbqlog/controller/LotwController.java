package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.AccessService;
import xyz.mlxkj.gbqlog.service.AsyncJobService;
import xyz.mlxkj.gbqlog.service.LotwService;
import xyz.mlxkj.gbqlog.dto.LotwFixDtos;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

/**
 * LoTW 同步接口。
 *
 * <p>签名在服务端本地完成，用户只需上传一次 .p12 证书；
 * 上传不需要 LoTW 账号密码，只有「下载确认结果」才需要。</p>
 */
@RestController
@RequestMapping("/api/lotw")
@RequiredArgsConstructor
public class LotwController {

    private final LotwService lotwService;
    private final AsyncJobService asyncJobService;
    private final AccessService accessService;

    // ---------------------------------------------------------------- 证书

    /** 导入 .p12 证书（TQSL 导出时通常不设密码，密码可留空） */
    @PostMapping(value = "/certs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> importCert(@RequestPart("file") MultipartFile file,
                                                       @RequestParam(required = false) String password) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        return ApiResponse.ok(lotwService.importCertificate(file, password, SecurityUtils.requireUser()));
    }

    @GetMapping("/certs")
    public ApiResponse<List<Map<String, Object>>> certs() {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        return ApiResponse.ok(lotwService.listCertificates(SecurityUtils.requireUser()));
    }

    @DeleteMapping("/certs/{id}")
    public ApiResponse<Void> deleteCert(@PathVariable Long id) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        lotwService.deleteCertificate(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    // ---------------------------------------------------------------- 账号

    public record AccountRequest(String login, String password) {
    }

    public record AutoUploadRequest(Boolean enabled, Integer intervalHours,
                                    Boolean downloadEnabled, Integer downloadIntervalHours) {
    }

    @PostMapping("/account")
    public ApiResponse<Void> saveAccount(@RequestBody AccountRequest req) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        lotwService.saveAccount(req.login(), req.password(), SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @PostMapping("/account/auto")
    public ApiResponse<Void> saveAutoUpload(@RequestBody AutoUploadRequest req) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        lotwService.saveAutoUpload(req.enabled(), req.intervalHours(),
                req.downloadEnabled(), req.downloadIntervalHours(), SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @GetMapping("/account")
    public ApiResponse<Map<String, Object>> account() {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        return ApiResponse.ok(lotwService.accountView(SecurityUtils.requireUser()));
    }

    @DeleteMapping("/account")
    public ApiResponse<Void> deleteAccount() {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        lotwService.deleteAccount(SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    // ---------------------------------------------------------------- 同步

    /**
     * 上传未同步的 QSO（账号级）。
     *
     * <p>{@code logbookId} 只为兼容老前端保留：传了也忽略，范围一律是
     * 当前账号有写权限的全部日志簿。</p>
     */
    @PostMapping("/upload")
    public ApiResponse<AsyncJobService.Job> upload(@RequestParam(required = false) Long logbookId) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        xyz.mlxkj.gbqlog.security.AuthUser user = SecurityUtils.requireUser();
        return ApiResponse.ok(asyncJobService.start("LOTW_UPLOAD", user,
                () -> lotwService.upload(user)));
    }

    /**
     * 只导出 tQ8（不上传）。可以拿这个文件让官方 TQSL 检查签名是否有效，
     * 或者在不开放外网的机器上手动提交。
     */
    @GetMapping("/tq8")
    public org.springframework.http.ResponseEntity<byte[]> tq8(@RequestParam(required = false) Long logbookId) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        byte[] data = lotwService.exportTq8(SecurityUtils.requireUser());
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition",
                        org.springframework.http.ContentDisposition.attachment()
                                .filename("gbqlog-lotw.tq8").build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data);
    }

    /** 下载 LoTW 确认结果并回写 */
    @PostMapping("/download")
    public ApiResponse<Map<String, Object>> download(@RequestParam(required = false) Integer sinceDays,
                                                      @RequestParam(required = false) Boolean all) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        return ApiResponse.ok(lotwService.download(sinceDays, all, SecurityUtils.requireUser()));
    }

    /** 同步状态：待上传 / 已上传 / 已确认（全账号）+ 证书 + 账号 */
    @GetMapping("/runs")
    public ApiResponse<xyz.mlxkj.gbqlog.common.PageResult<java.util.Map<String, Object>>> runs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        accessService.requireLotwManager(SecurityUtils.requireUser());
        return ApiResponse.ok(lotwService.runs(SecurityUtils.requireUser(), page, size));
    }

    /** LoTW 报告与本地台站呼号不一致的待处理确认。 */
    @GetMapping("/mismatches")
    public ApiResponse<java.util.List<java.util.Map<String, Object>>> mismatches() {
        return ApiResponse.ok(lotwService.mismatches(SecurityUtils.requireUser()));
    }

    /** 批量/单条更换台站并回写 LoTW 确认。 */
    @PostMapping("/mismatches/fix")
    public ApiResponse<java.util.Map<String, Object>> fixMismatches(
            @RequestBody LotwFixDtos.MismatchFixRequest req) {
        return ApiResponse.ok(lotwService.fixMismatches(req, SecurityUtils.requireUser()));
    }

    /** 管理员台站一致性检查：my_grid 与当前台站 grid 不一致的 QSO。 */
    @GetMapping("/station-grid-consistency")
    public ApiResponse<List<Map<String, Object>>> stationConsistency() {
        return ApiResponse.ok(lotwService.stationConsistency(SecurityUtils.requireUser()));
    }

    @GetMapping("/station-grid-consistency/export")
    public ResponseEntity<byte[]> exportStationConsistency() {
        byte[] data = lotwService.exportStationConsistency(SecurityUtils.requireUser());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("gbqlog-station-consistency-" + java.time.LocalDate.now() + ".csv")
                        .build().toString())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(data);
    }

    @PostMapping("/station-grid-consistency/fix")
    public ApiResponse<Map<String, Object>> fixStationConsistency(
            @RequestBody LotwFixDtos.ConsistencyFixRequest req) {
        return ApiResponse.ok(lotwService.fixStationConsistency(req, SecurityUtils.requireUser()));
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(@RequestParam(required = false) Long logbookId) {
        return ApiResponse.ok(lotwService.status(SecurityUtils.requireUser()));
    }
}
