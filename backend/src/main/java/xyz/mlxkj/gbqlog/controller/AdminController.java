package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.AuditLog;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.AdminService;
import xyz.mlxkj.gbqlog.service.AppSettingService;
import xyz.mlxkj.gbqlog.service.AsyncJobService;
import xyz.mlxkj.gbqlog.service.AuditService;
import xyz.mlxkj.gbqlog.service.DxccUpdateService;
import xyz.mlxkj.gbqlog.service.LogbookService;
import xyz.mlxkj.gbqlog.service.MiniProgramCodeService;
import xyz.mlxkj.gbqlog.service.MiniProgramSettingsService;
import xyz.mlxkj.gbqlog.service.MailService;
import xyz.mlxkj.gbqlog.service.MailTemplateService;
import xyz.mlxkj.gbqlog.service.SatelliteDataService;
import xyz.mlxkj.gbqlog.service.SiteSettingsService;
import xyz.mlxkj.gbqlog.service.SpotService;
import xyz.mlxkj.gbqlog.service.StatService;
import xyz.mlxkj.gbqlog.service.SubdivisionService;
import xyz.mlxkj.gbqlog.service.UpdateApplyService;
import xyz.mlxkj.gbqlog.service.DataMigrationService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class AdminController {

    private final AdminService adminService;
    private final StatService statService;
    private final DxccUpdateService dxccUpdateService;
    private final MailService mailService;
    private final MiniProgramSettingsService miniProgramSettingsService;
    private final MiniProgramCodeService miniProgramCodeService;
    private final MailTemplateService mailTemplateService;
    private final AppSettingService settings;
    private final AuditService auditService;
    private final LogbookService logbookService;
    private final SubdivisionService subdivisionService;
    private final SatelliteDataService satelliteDataService;
    private final SiteSettingsService siteSettingsService;
    private final SpotService spotService;
    private final AsyncJobService asyncJobService;
    private final UpdateApplyService updateApplyService;
    private final DataMigrationService dataMigrationService;
    private final xyz.mlxkj.gbqlog.config.AppProperties props;

    @GetMapping("/migration/export")
    public ResponseEntity<byte[]> exportMigration() {
        byte[] data = dataMigrationService.exportAll();
        auditService.log("DATA_MIGRATION_EXPORT", "database", null, "完整迁移包 " + data.length + "B");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("gbqlog-migration-" + java.time.LocalDate.now() + ".json").build().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @PostMapping(value = "/migration/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> importMigration(@RequestParam("file") MultipartFile file) {
        Map<String, Object> out;
        try {
            out = dataMigrationService.importAll(file.getBytes());
        } catch (java.io.IOException e) {
            throw new xyz.mlxkj.gbqlog.common.BizException(400, "读取迁移包失败");
        }
        auditService.log("DATA_MIGRATION_IMPORT", "database", null, String.valueOf(out.get("counts")));
        return ApiResponse.ok(out);
    }

    @GetMapping("/users")
    public ApiResponse<PageResult<AppUser>> users(@RequestParam(required = false) String keyword,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.users(keyword, page, size));
    }

    @PutMapping("/users/{id}")
    public ApiResponse<Void> updateUser(@PathVariable Long id, @RequestBody Map<String, String> body) {
        adminService.updateUser(id, body.get("role"), body.get("status"), SecurityUtils.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/users/{id}/reset-password")    public ApiResponse<Void> resetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        adminService.resetPassword(id, body.get("password"));
        return ApiResponse.ok();
    }

    @DeleteMapping("/users/{id}")
    public ApiResponse<Void> deleteUser(@PathVariable Long id) {
        adminService.deleteUser(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }

    @GetMapping("/audit")
    public ApiResponse<PageResult<AuditLog>> audit(@RequestParam(required = false) String action,
                                                  @RequestParam(required = false) String clientType,
                                                  @RequestParam(required = false) String actorType,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminService.auditLogs(action, clientType, actorType, page, size));
    }

    @GetMapping("/audit/export")
    public ResponseEntity<byte[]> exportAudit(@RequestParam(defaultValue = "json") String format,
                                              @RequestParam(required = false) Integer limit,
                                              @RequestParam(required = false) Integer days,
                                              @RequestParam(required = false) String clientType,
                                              @RequestParam(required = false) String actorType) {
        String fmt = "txt".equalsIgnoreCase(format) ? "txt" : "json";
        byte[] data = auditService.export(fmt, limit, days, clientType, actorType);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("gbqlog-audit-" + java.time.LocalDate.now() + "." + fmt).build().toString())
                .contentType("txt".equals(fmt) ? MediaType.TEXT_PLAIN : MediaType.APPLICATION_JSON)
                .body(data);
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(statService.globalStats());
    }

    /** 纯文本运行状态：给管理员排障用，不做可视化。 */
    @GetMapping("/runtime")
    public ApiResponse<Map<String, Object>> runtime() {
        Runtime rt = Runtime.getRuntime();
        java.lang.management.RuntimeMXBean mx = java.lang.management.ManagementFactory.getRuntimeMXBean();
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("version", props.getVersion());
        m.put("uptimeSeconds", mx.getUptime() / 1000);
        m.put("startedAt", java.time.Instant.ofEpochMilli(mx.getStartTime()).toString());
        m.put("javaVersion", System.getProperty("java.version"));
        m.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        m.put("processors", rt.availableProcessors());
        m.put("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024);
        m.put("heapMaxMb", rt.maxMemory() / 1024 / 1024);
        m.put("threads", java.lang.management.ManagementFactory.getThreadMXBean().getThreadCount());
        m.put("timezone", java.util.TimeZone.getDefault().getID());
        m.put("serverTimeUtc", java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).toString());
        return ApiResponse.ok(m);
    }

    // ------------------------------------------------------------------
    // 孤儿日志簿（历史交付脚本直接插表，成员表一行都没写）
    // ------------------------------------------------------------------

    /**
     * 成员表为空、但确实存着通联记录的日志簿。
     *
     * <p>这类簿只有系统管理员看得见，普通用户连列表里都选不到 ——
     * 交付数据「导进去了却谁都看不见」就是这个形态。</p>
     */
    @GetMapping("/logbooks/orphans")
    public ApiResponse<List<Map<String, Object>>> orphanLogbooks() {
        return ApiResponse.ok(logbookService.listOrphans());
    }

    /** 把孤儿日志簿绑定给一个账号（写成 OWNER），绑定后该账号即可正常读写。 */
    @PostMapping("/logbooks/{id}/owner")
    public ApiResponse<Map<String, Object>> bindLogbookOwner(@PathVariable Long id,
                                                             @Valid @RequestBody DomainDtos.LogbookOwnerRequest req) {
        return ApiResponse.ok(logbookService.bindOwner(id, req.userId()));
    }

    // ------------------------------------------------------------------
    @GetMapping("/site-settings")
    public ApiResponse<Map<String, Object>> siteSettings() {
        return ApiResponse.ok(siteSettingsService.adminView());
    }

    @PutMapping("/site-settings")
    public ApiResponse<Void> saveSiteSettings(@RequestBody Map<String, String> body) {
        siteSettingsService.save(body);
        return ApiResponse.ok();
    }

    @PostMapping("/spots/refresh")
    public ApiResponse<Map<String, Object>> refreshSpots() {
        return ApiResponse.ok(spotService.refresh());
    }

    // 参考数据（卫星 / POTA）
    @GetMapping("/refdata")
    public ApiResponse<Map<String, Object>> refdata() {
        return ApiResponse.ok(satelliteDataService.status());
    }

    @PostMapping("/refdata/satellite/refresh")
    public ApiResponse<AsyncJobService.Job> refreshSatellites() {
        return ApiResponse.ok(asyncJobService.start("SATELLITE_UPDATE",
                xyz.mlxkj.gbqlog.security.SecurityUtils.requireUser(),
                satelliteDataService::refreshSatellites));
    }

    @PostMapping("/refdata/pota/refresh")
    public ApiResponse<AsyncJobService.Job> refreshPota() {
        return ApiResponse.ok(asyncJobService.start("POTA_UPDATE",
                xyz.mlxkj.gbqlog.security.SecurityUtils.requireUser(),
                satelliteDataService::refreshPota));
    }

    @GetMapping("/jobs")
    public ApiResponse<List<AsyncJobService.Job>> jobs(
            @RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(asyncJobService.recent(limit));
    }

    @GetMapping("/jobs/{id}")
    public ApiResponse<AsyncJobService.Job> job(@PathVariable Long id) {
        return ApiResponse.ok(asyncJobService.get(id));
    }

    // DXCC 前缀库
    // ------------------------------------------------------------------

    /** DXCC 前缀库当前状态：数据源地址、最后检查/更新时间、实体与前缀条数。 */
    @GetMapping("/dxcc")
    public ApiResponse<Map<String, Object>> dxcc() {
        return ApiResponse.ok(dxccUpdateService.status());
    }

    /**
     * 手动检查并更新 DXCC 前缀库。
     *
     * @param force true 时忽略 ETag / If-Modified-Since 强制重新下载
     */
    @PostMapping("/dxcc/update")
    public ApiResponse<AsyncJobService.Job> updateDxcc(
            @RequestParam(defaultValue = "false") boolean force) {
        return ApiResponse.ok(asyncJobService.start("DXCC_UPDATE",
                xyz.mlxkj.gbqlog.security.SecurityUtils.requireUser(),
                () -> dxccUpdateService.update(force)));
    }

    /** 更新进度（终端弹窗轮询）。 */
    @GetMapping("/update/progress")
    public ApiResponse<java.util.Map<String, Object>> updateProgress() {
        return ApiResponse.ok(updateApplyService.progress());
    }

    /** 软件内立即更新：下载 Release 资产、写前端目录、替换自身 jar 后重启。 */
    @PostMapping("/update/apply")
    public ApiResponse<java.util.Map<String, Object>> applyUpdate(
            @RequestParam(required = false) String source) {
        return ApiResponse.ok(updateApplyService.applyNow(source));
    }

    // ------------------------------------------------------------------
    // QSO「地区」（DXCC 下一级）
    // ------------------------------------------------------------------

    /**
     * 按呼号重算 QSO 的地区列。
     *
     * <p>用途：DXCC 前缀库在线更新后、或本版规则文件修订后，让存量数据跟上。
     * 默认只补 {@code subdivision IS NULL} 的行（幂等，第二次 updated=0）；
     * {@code force=true} 时连非空行也重算。单行解析失败只计入 skipped，不中断整批。</p>
     *
     * @param body 可选 {"maxRows":n,"force":true}
     * @return {scanned, updated, skipped, elapsedMs}
     */
    @PostMapping("/subdivision/backfill")
    public ApiResponse<Map<String, Object>> backfillSubdivision(
            @RequestBody(required = false) Map<String, Object> body) {
        int maxRows = props.getSubdivision().getBackfill().getMaxRows();
        boolean force = false;
        if (body != null) {
            Object n = body.get("maxRows");
            if (n != null) {
                try {
                    maxRows = Integer.parseInt(String.valueOf(n));
                } catch (NumberFormatException e) {
                    throw new xyz.mlxkj.gbqlog.common.BizException(400, "maxRows 必须是整数");
                }
            }
            force = Boolean.parseBoolean(String.valueOf(body.get("force")));
        }
        SubdivisionService.BackfillResult r = subdivisionService.backfill(maxRows, force);
        auditService.log("QSO_SUBDIVISION_BACKFILL", "qso", null,
                "地区回填：scanned=" + r.scanned() + " updated=" + r.updated()
                        + " skipped=" + r.skipped() + (force ? "（force）" : ""));
        return ApiResponse.ok(Map.of(
                "scanned", r.scanned(),
                "updated", r.updated(),
                "skipped", r.skipped(),
                "elapsedMs", r.elapsedMs()));
    }

    // ------------------------------------------------------------------
    // SMTP 邮件（公开页索取地址、发送确认/签收链接都用它）
    // ------------------------------------------------------------------

    /** 当前生效的 SMTP 配置。密码只回显是否已设置，不回明文。 */
    @GetMapping("/mail-settings")
    public ApiResponse<Map<String, Object>> mailSettings() {
        return ApiResponse.ok(mailService.status());
    }

    // ---------- 微信小程序配置（运行时配置，存 app_setting） ----------

    @GetMapping("/miniprogram-settings")
    public ApiResponse<Map<String, Object>> miniProgramSettings() {
        return ApiResponse.ok(miniProgramSettingsService.adminView());
    }

    @PutMapping("/miniprogram-settings")
    public ApiResponse<Map<String, Object>> saveMiniProgramSettings(@RequestBody Map<String, String> body) {
        Map<String, Object> updated = miniProgramSettingsService.save(body);
        String appId = String.valueOf(updated.getOrDefault("appId", ""));
        auditService.log("MINIPROGRAM_SETTINGS_SAVE", "app_setting", null,
                "微信小程序配置已更新（启用=" + updated.get("enabled")
                        + "，AppID=" + (appId.isBlank() ? "未填写" : appId) + "）");
        return ApiResponse.ok(updated);
    }

    /** 验证当前小程序配置是否真的能换取 access_token 并生成小程序码（只返回测试图，不落库）。 */
    @PostMapping("/miniprogram-settings/test")
    public ApiResponse<Map<String, Object>> testMiniProgramSettings() {
        Map<String, Object> out = miniProgramCodeService.testConnection();
        auditService.log("MINIPROGRAM_SETTINGS_TEST", "app_setting", null, "验证微信小程序生码配置");
        return ApiResponse.ok(out);
    }

    /**
     * 保存 SMTP 配置（存 app_setting，立即生效）。host/port/username/from/ssl
     * 传空串表示清除该键回落到环境变量；password 传空串表示保持原值不变。
     */
    @PutMapping("/mail-settings")
    public ApiResponse<Map<String, Object>> saveMailSettings(@RequestBody Map<String, String> body) {
        String host = trimToNull(body.get("host"));
        settings.put(MailService.KEY_HOST, host);
        if (body.containsKey("port")) {
            String port = trimToNull(body.get("port"));
            if (port != null && !port.matches("\\d{1,5}")) {
                throw new xyz.mlxkj.gbqlog.common.BizException(400, "端口必须是数字");
            }
            settings.put(MailService.KEY_PORT, port);
        }
        if (body.containsKey("username")) {
            settings.put(MailService.KEY_USERNAME, trimToNull(body.get("username")));
        }
        // 密码：填了才覆盖，空串=保持不变；显式传 "-" 表示清除
        String pwd = body.get("password");
        if (pwd != null) {
            if ("-".equals(pwd)) {
                settings.remove(MailService.KEY_PASSWORD);
            } else if (!pwd.isBlank()) {
                settings.put(MailService.KEY_PASSWORD, pwd);
            }
        }
        if (body.containsKey("from")) {
            settings.put(MailService.KEY_FROM, trimToNull(body.get("from")));
        }
        if (body.containsKey("ssl")) {
            settings.put(MailService.KEY_SSL,
                    Boolean.parseBoolean(String.valueOf(body.get("ssl"))) ? "true" : "false");
        }
        auditService.log("MAIL_SETTINGS_SAVE", "app_setting", null,
                "SMTP 配置已更新（host=" + (host == null ? "未配置" : host) + "）");
        return ApiResponse.ok(mailService.status());
    }

    /** 用当前配置发一封测试邮件，验证 SMTP 是否真的可用。 */
    /** 邮件模板列表（含占位符清单）。 */
    @GetMapping("/mail-templates")
    public ApiResponse<Map<String, Object>> mailTemplates() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("templates", mailTemplateService.list());
        m.put("placeholders", mailTemplateService.placeholders());
        return ApiResponse.ok(m);
    }

    /** 保存一个邮件模板。 */
    @GetMapping("/mail-templates/{type}/preview")
    public ApiResponse<Map<String, Object>> previewMailTemplate(
            @PathVariable String type,
            @RequestParam(defaultValue = "zh") String lang) {
        return ApiResponse.ok(mailTemplateService.preview(type, lang));
    }

    @PutMapping("/mail-templates/{type}")
    public ApiResponse<Void> saveMailTemplate(@PathVariable String type,
                                              @RequestBody Map<String, String> body) {
        mailTemplateService.save(type, body.getOrDefault("lang", "zh"), body.get("subject"), body.get("body"));
        auditService.log("MAIL_TEMPLATE_UPDATE", "app_setting", null, "邮件模板 " + type);
        return ApiResponse.ok(null);
    }

    /** 恢复一个邮件模板的默认内容。 */
    @PostMapping("/mail-templates/{type}/reset")
    public ApiResponse<Void> resetMailTemplate(@PathVariable String type,
                                               @RequestBody(required = false) Map<String, String> body) {
        mailTemplateService.reset(type, body.getOrDefault("lang", "zh"));
        auditService.log("MAIL_TEMPLATE_RESET", "app_setting", null, "邮件模板 " + type);
        return ApiResponse.ok(null);
    }

    @PostMapping("/mail-settings/test")
    public ApiResponse<Void> testMail(@RequestBody Map<String, String> body) {
        String to = body.getOrDefault("email", "").trim();
        if (to.isEmpty()) {
            throw new xyz.mlxkj.gbqlog.common.BizException(400, "请填写测试收件邮箱");
        }
        mailTemplateService.sendTest(to, SecurityUtils.requireUser().username(),
                body.getOrDefault("lang", "zh"));
        return ApiResponse.ok();
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
