package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.AdifService;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/logbooks/{logbookId}/adif")
@RequiredArgsConstructor
public class AdifController {

    private final AdifService adifService;

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QsoDtos.ImportResult> importFile(@PathVariable Long logbookId,
                                                        @RequestPart(required = false) MultipartFile file,
                                                        @RequestParam(required = false) String content,
                                                        @RequestParam(defaultValue = "true") boolean skipDuplicates,
                                                        @RequestParam(required = false) Long stationId,
                                                        @RequestParam(required = false) Long deviceId,
                                                        @RequestParam(required = false) String stationCallsign,
                                                        @RequestParam(required = false) String operatorCallsign,
                                                        @RequestParam(required = false) String antenna,
                                                        @RequestParam(required = false) java.math.BigDecimal txPower) throws Exception {
        String text = content;
        if (file != null && !file.isEmpty()) {
            text = new String(file.getBytes(), StandardCharsets.UTF_8);
        }
        if (text == null || text.isBlank()) {
            return ApiResponse.error(400, "请上传 ADIF 文件或粘贴 ADIF 内容");
        }
        QsoDtos.ImportOptions defaults = new QsoDtos.ImportOptions(
                logbookId, skipDuplicates, "ADIF", stationId, deviceId,
                stationCallsign, operatorCallsign, antenna, txPower, false);
        return ApiResponse.ok(adifService.importAdif(text, logbookId, skipDuplicates,
                SecurityUtils.requireUser(), defaults));
    }

    @GetMapping("/export-fields")
    public ApiResponse<java.util.Map<String, Object>> exportFields(@PathVariable Long logbookId) {
        return ApiResponse.ok(adifService.exportCatalog(logbookId, SecurityUtils.requireUser()));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@PathVariable Long logbookId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end,
                                         @RequestParam(required = false) String preset,
                                         @RequestParam(required = false) String fields) {
        String adif = adifService.exportAdif(logbookId, start, end, SecurityUtils.requireUser(), preset, fields);
        byte[] bytes = adif.getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("gbqlog-" + logbookId + ".adi").build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(bytes);
    }
}
