package xyz.mlxkj.gbqlog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class DomainDtos {

    private DomainDtos() {
    }

    public record StationRequest(
            @NotBlank(message = "台站名称不能为空")
            @Size(max = 64, message = "台站名称最多 64 个字符") String name,
            @NotBlank(message = "呼号不能为空")
            @Size(max = 32, message = "呼号最多 32 个字符") String callsign,
            /**
             * 执照呼号本体（不含前后缀）。留空时从 {@code callsign} 里剥出来。
             *
             * <p>日志簿按本体归一本，所以本体才是台站的身份；
             * 前后缀只是「这次在哪里操作」的配置。</p>
             */
            @Size(max = 32, message = "执照呼号最多 32 个字符") String baseCallsign,
            /** 呼号前缀，如 {@code 5}；留空表示不加 */
            @Size(max = 16, message = "呼号前缀最多 16 个字符") String callsignPrefix,
            /** 呼号后缀，如 {@code 5} / {@code P} / {@code /5}；留空表示不加 */
            @Size(max = 16, message = "呼号后缀最多 16 个字符") String callsignSuffix,
            String grid,
            BigDecimal latitude,
            BigDecimal longitude,
            String qth,
            String note,
            /** 省/州：中国填省份，美国填州缩写等；参与 LoTW 签名 */
            String state,
            /** IOTA 编号，如 AS-131 */
            String iota,
            /** POTA 激活编号，如 CN-0954 */
            String potaRef,
            /** 该台站默认设备 id */
            Long defaultDeviceId,
            /** 该台站默认天线 */
            /** 该台站默认功率 W */
            /** 台站 CQ 分区（1-40），留空按 DXCC/省份推导 */
            Integer cqZone,
            /** 台站 ITU 分区（1-90），留空按 DXCC/省份推导 */
            Integer ituZone
    ) {
    }

    public record LogbookRequest(
            /**
             * 台站；留空时后端取当前账号 id 最小的台站，一个台站都没有才报错。
             *
             * <p>日志簿按台站归一本：网格 / 分区 / IOTA / 州都跟着台站走，
             * 同一呼号的多台各记各的。同一个台站重复建簿会被拒绝。</p>
             */
            Long stationId,
            @NotBlank(message = "日志簿名称不能为空")
            @Size(max = 64, message = "日志簿名称最多 64 个字符") String name,
            /** 描述；留空就是空，后端不再补默认文案 */
            @Size(max = 255, message = "描述最多 255 个字符") String description,
            String visibility
    ) {
    }

    public record MemberRequest(@NotNull Long userId, @NotBlank String role) {
    }

    /**
     * 系统管理员预先配置呼号（无需审批）。
     *
     * @param userId 归属账号，留空则归属于当前管理员本人
     */
    public record CallsignRequest(@NotBlank(message = "呼号不能为空")
                                  @Size(max = 32, message = "呼号最多 32 个字符") String callsign,
                                  Long userId,
                                  String qslName, String qslAddress, String qslTelephone,
                                  String qslZipCode, String qslCountry, String qslProvince,
                                  String qslCity) {
    }

    /** 呼号 QSL 通信地址维护。 */
    public record CallsignAddressRequest(String name, String address, String telephone,
                                         String zipCode, String country, String province,
                                         String city) {
    }

    /**
     * 呼号归属转移（换绑）请求。
     *
     * @param userId 新归属账号；必填，且不能是当前操作者自己
     */
    public record CallsignTransferRequest(@NotNull(message = "请选择目标账号") Long userId) {
    }

    /**
     * 孤儿日志簿绑定归属账号（管理端）。
     *
     * @param userId 要写成 OWNER 的账号
     */
    public record LogbookOwnerRequest(@NotNull(message = "请选择归属账号") Long userId) {
    }

    public record DeviceRequest(
            @NotBlank(message = "设备编号不能为空")
            @Size(max = 16, message = "设备编号最多 16 个字符") String dno,
            @NotBlank(message = "设备名称不能为空")
            @Size(max = 64, message = "设备名称最多 64 个字符") String name,
            String serialNo,
            String deviceType,
            String antenna,
            java.math.BigDecimal powerWatts,
            String note
    ) {
    }

    public record QslRequest(
            @NotNull Long logbookId,
            Long qsoId,
            @NotBlank String direction,
            String status,
            String contactCallsign,
            String mailWay,
            String mailNo,
            String trackingNo,
            /** 卡片图片库编号；优先于 imageUrl */
            String imageCode,
            String imageUrl,
            String note,
            /** ADIF QSL_SENT_VIA / QSL_RCVD_VIA：B 卡片局 / D 直邮 / E 电子 / M 管理员 */
            String qslVia,
            /** 来卡实际收到日期（仅 IN 使用）；不传则用当前 UTC 日期 */
            java.time.LocalDate receivedDate,
  /** 一张卡可关联多条同呼号 QSO；兼容旧 qsoId 单值。 */
  java.util.List<Long> qsoIds,
  /** PHYSICAL=实体卡（必须 imageCode）；ELECTRONIC=电子卡（用邮件模板背景图，imageCode 为空）。 */
  String cardType,
  Long eqslTemplateId
    ) {
    }

    /**
     * 卡片状态流转。status 取值按方向区分：
     * OUT: PENDING -> QUEUED -> SENT -> SIGNED，或 IGNORED / CANCELLED
     * IN : EXPECTED -> REQUESTED -> RECEIVED -> SIGNED，或 CANCELLED
     * qslVia 为 ADIF 的 QSL_SENT_VIA / QSL_RCVD_VIA（B/D/E/M）。
     */
    public record QslActionRequest(String status, String mailWay, String mailNo,
                                   String trackingNo, String imageCode, String imageUrl,
  String qslVia, String note, String signedBy,
  java.util.List<Long> qsoIds,
  String cardType, Long eqslTemplateId) {
  }

  /** 卡面巡检补图：实体卡给 imageCode；电子卡给 eqslTemplateId（或保留已有 imageUrl）。 */
  public record QslFaceRequest(String cardType, String imageCode, String imageUrl, Long eqslTemplateId) {
  }

    /** 收卡管理：直接写 QSO 的 QSL_RCVD 字段（来卡不以 qsl_card 为唯一来源）。 */
    public record QslReceivedRequest(Boolean received, java.time.LocalDate date, String via) {
    }

    /** 批量 QSL 操作：老版本「批量发送 / 批量收到 / 批量改状态」。 */
    public record QslBulkRequest(List<Long> ids, String status, String mailWay,
                                 String mailNo, String imageCode) {
    }

    public record CardExchangeRequest(@NotNull Long logbookId, @NotBlank String callsign, String receive, String send, Integer cardCount) {
    }

    public record TimeRange(LocalDateTime start, LocalDateTime end) {
    }
}
