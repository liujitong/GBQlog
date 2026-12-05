package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.dto.QsoDtos;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.QlogImportService;

/**
 * QLog 桌面版日志库导入。
 *
 * <p>单独一个端点而不是塞进 ADIF 导入：上传的是 SQLite 二进制文件，
 * 而不是 UTF-8 文本，共用一个入口既没法按内容判断类型，报错也没法说清楚。</p>
 */
@RestController
@RequestMapping("/api/logbooks/{logbookId}/qlog")
@RequiredArgsConstructor
public class QlogController {

    private final QlogImportService qlogImportService;

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QsoDtos.ImportResult> importDb(@PathVariable Long logbookId,
                                                      @RequestPart(required = false) MultipartFile file,
                                                      @RequestParam(defaultValue = "true") boolean skipDuplicates,
                                                      @RequestParam(required = false) Long stationId,
                                                      @RequestParam(required = false) Long deviceId,
                                                      @RequestParam(required = false) String stationCallsign,
                                                      @RequestParam(required = false) String operatorCallsign,
                                                      @RequestParam(required = false) String antenna,
                                                      @RequestParam(required = false) java.math.BigDecimal txPower)
            throws Exception {
        QsoDtos.ImportOptions defaults = new QsoDtos.ImportOptions(
                logbookId, skipDuplicates, "QLOG", stationId, deviceId,
                stationCallsign, operatorCallsign, antenna, txPower, false);
        return ApiResponse.ok(qlogImportService.importDb(file, logbookId, skipDuplicates,
                SecurityUtils.requireUser(), defaults));
    }
}
