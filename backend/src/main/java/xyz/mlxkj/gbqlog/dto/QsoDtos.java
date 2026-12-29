package xyz.mlxkj.gbqlog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class QsoDtos {

    private QsoDtos() {
    }

    /**
     * 新增/修改 QSO 的入参。时间为 UTC；频率单位 MHz。
     *
     * <p>频率、功率、双方 RST 是判定一次通联是否成立的最小信息，缺了它们事后
     * 既没法做波段统计也没法证明交换过报告，因此这里按必填校验。
     * 波段不在此列：它可由频率推导（{@code RefDataService.bandOf}），
     * 让调用方少填一个字段；设备同理（ADIF 导入的历史记录本来就没有设备）。</p>
     */
    public record QsoRequest(
            @NotNull(message = "请选择日志簿") Long logbookId,
            /** 本次使用的台站；不传时取该执照呼号下的第一个台站（兼容旧客户端） */
            Long stationId,
            @NotBlank(message = "对方呼号不能为空") String callsign,
            @NotBlank(message = "模式不能为空") String mode,
            @NotNull(message = "通联时间不能为空") LocalDateTime qsoTimeUtc,
            String band,
            @NotNull(message = "频率不能为空") BigDecimal freqMhz,
            BigDecimal freqRxMhz,
            String submode,
            @NotBlank(message = "我方 RST 不能为空") String rstSent,
            @NotBlank(message = "对方 RST 不能为空") String rstRecv,
            @NotNull(message = "功率不能为空") BigDecimal txPower,
            BigDecimal rxPower,
            String grid,
            BigDecimal lat,
            BigDecimal lon,
            String qth,
            String name,
            String state,
            String cnty,
            String iota,
            String sotaRef,
            String potaRef,
            String wwffRef,
            String qslSent,
            String qslRcvd,
            String qslSentVia,
            String qslRcvdVia,
            String lotwSent,
            String lotwRcvd,
            String eqslSent,
            String eqslRcvd,
            String contestId,
            String srx,
            String stx,
            String propMode,
            String satName,
            String satMode,
            String rig,
            String antenna,
            /** 对方天馈（ADIF ANTENNA） */
            String peerAntenna,
            /** 确认来源：PUBLIC_LINK/MANUAL/IMPORT/LOTW/EQSL */
            String confirmSource,
            Long deviceId,
            String email,
            String qslVia,
            String remark,
            String notes
    ) {
    }

    public record QsoView(
            Long id,
            Long logbookId,
            String logbookName,
            Long stationId,
            String stationName,
            Long operatorUserId,
            String operatorName,
            String stationCallsign,
            String operatorCallsign,
            String callsign,
            String band,
            BigDecimal freqMhz,
            String mode,
            String submode,
            LocalDateTime qsoTimeUtc,
            String rstSent,
            String rstRecv,
            BigDecimal txPower,
            String grid,
            String country,
            /** DXCC 实体的标准中文名（展示用；中国香港 / 中国澳门 / 中国台湾 / 中国 / 黄岩岛） */
            String countryZh,
            /** DXCC 实体英文名（ADIF / Wavelog 互换用） */
            String countryEn,
            String cont,
            Integer dxcc,
            /** 对方 CQ / ITU 分区（LoTW/ADIF 有值才落库；空时仅展示计算值） */
            Integer cqz,
            Integer ituz,
            /** true 表示上面省份/分区是按对方呼号推算的展示值，尚未经 LoTW/人工确认 */
            Boolean stateInferred,
            Boolean zoneInferred,
            /** 省级行政区（仅中国相关实体有值，如「江西省」），与 DXCC 实体无关 */
            String state,
            /** DXCC 实体之下一级地区（中国省级行政区 / 日本呼号区）；港澳台与未覆盖实体为 null */
            String subdivision,
            /** 地区的英文值（江西 → Jiangxi、关东 → Kanto） */
            String subdivisionEn,
            String pfx,
            /** 国旗 emoji，由 country 换算；台湾地区与南海诸岛用五星红旗，港澳用区旗 */
            String flag,
            /**
             * 旗帜对应的 ISO 3166-1 二字码（小写），前端用它渲染 SVG 旗帜。
             *
             * <p>单独给一个字段而不是让前端反解 emoji：Windows 的字体把 emoji
             * 渲染成字母方块，反解回来既不可靠也看不出问题。</p>
             */
            String flagIso2,
            String qslSent,
            String qslRcvd,
            String qslSentVia,
            String qslRcvdVia,
            LocalDate qslSentDate,
            LocalDate qslRcvdDate,
            String lotwSent,
            String lotwRcvd,
            LocalDateTime lotwSentAt,
            String eqslSent,
            String eqslRcvd,
            String remark,
            String notes,
            /** 对方天馈（ADIF ANTENNA） */
            String peerAntenna,
            String antenna,
            String rig,
            /** 使用的设备；编辑时必须回填，否则保存会把原有设备清空 */
            Long deviceId,
            String qth,
            String name,
            String email,
            String qslVia,
            String iota,
            String sotaRef,
            String potaRef,
            String propMode,
            String satName,
            String satMode,
            /** 通联确认 */
            LocalDateTime confirmedAt,
            String confirmSource,
            String confirmNote,
            String cardNeed,
            /** 卡片签收 */
            LocalDateTime signedAt,
            String stationQth,
            String stationGrid,
            String stationCountry,
            String stationState,
            String deviceName,
            String deviceDno,
            String deviceAntenna,
            java.math.BigDecimal devicePowerWatts,
            java.math.BigDecimal freqRxMhz,
            java.math.BigDecimal rxPower,
            java.math.BigDecimal lat,
            java.math.BigDecimal lon,
            String cnty,
            String wwffRef,
            String contestId,
            String srx,
            String stx,
            String myGrid,
            java.math.BigDecimal myLat,
            java.math.BigDecimal myLon,
            Double distanceKm,
            String publicToken
    ) {
    }

    public record ImportResult(
            int imported,
            int duplicated,
            int failed,
            long total,
            List<String> messages,
            List<QsoView> preview
    ) {
    }

    /**
     * 导入时套用的默认值。
     *
     * <p>ADIF / QLog 文件里的 {@code MY_*} 字段经常是空的（尤其老版本导出），
     * 所以导入前让操作者先选好「这些记录是在哪个台站、用哪台设备做的」，
     * 缺失的部分按这里填，文件里有的值不覆盖。</p>
     */
    public record ImportOptions(
            @NotNull Long logbookId,
            boolean skipDuplicates,
            String source,
            /** 默认台站（本台地址/网格/经纬度都从它取） */
            Long stationId,
            /** 默认设备 */
            Long deviceId,
            /** 默认本台呼号；留空则用台站上的呼号 */
            String stationCallsign,
            /** 默认操作呼号；留空则用本台呼号 */
            String operatorCallsign,
            /** 默认本台天线 */
            String antenna,
            /** 默认发射功率（W） */
            java.math.BigDecimal txPower,
            /**
             * 强制用所选台站覆盖文件里的 {@code STATION_CALLSIGN} / {@code MY_*}。
             *
             * <p>Wavelog 兼容接口（WLGate / TX5DR 等）按 {@code station_profile_id}
             * 上传时必须为 true：调用方在客户端选的「台站配置」才是权威值，
             * 文件里自带的呼号/网格往往来自客户端自己的默认值，照抄会把数据记到别的台站上。</p>
             */
            boolean forceStation
    ) {
    }

    /**
     * 对方通过公开链接「确认通联」：确认这次 QSO 真实发生。
     * 与「签收卡片」是两个独立动作，不要混用。
     */
    public record PublicConfirmRequest(
            @NotBlank(message = "请填写你的呼号") String callsign,
            /** 对方使用的天馈 -> qso.peer_antenna，导出为 ADIF ANTENNA */
            String antenna,
            /** 对方对本次通联的说明 -> qso.confirm_note */
            String note,
            /** 对方记录的收/发信号报告，可与本机记录不同 */
            String rstSent,
            String rstRecv,
            /** 0 无需卡片 / 1 需要卡片 / 2 先前已交换过（沿用老版本语义） */
            String cardNeed
    ) {
    }

    /**
     * 对方通过公开链接「签收卡片」：确认收到了实寄卡片。
     */
    public record PublicSignRequest(
            String callsign,
            /** ADIF QSL_RCVD_VIA：B/D/E/M */
            String qslVia,
            String note
    ) {
    }

    /**
     * 访客在公开页填自己的邮箱，由系统把本台通信地址发过去。
     * 老版本是 GET + 明文参数，这里改为绑定 QSO 令牌的 POST。
     */
    public record AddressMailRequest(String email, String lang) {
    }

    /**
     * 本机把公开确认/签收链接发给对方邮箱（QSO 列表二维码弹窗、QSL 卡片管理）。
     * {@code kind}：confirm = 确认通联链接；sign = 卡片签收链接。
     */
    public record SendLinkRequest(
            @jakarta.validation.constraints.NotBlank(message = "请填写对方邮箱") String email,
            @jakarta.validation.constraints.NotBlank(message = "请选择要发送的链接类型") String kind,
            /** 可选附言，会附在邮件正文开头 */
            String note,
            /** zh / en */
            String lang
    ) {
    }

    /**
     * 快速 QSO 预校验：呼号 DXCC / 下一级地区、本日志簿内是否重复、历史通联次数与最近一次记录。
     * 仅返回当前登录用户有读权限的日志簿数据。
     */
    public record PrecheckResponse(
            String callsign,
            String country,
            String countryZh,
            String countryEn,
            String flag,
            String flagIso2,
            String subdivision,
            String subdivisionEn,
            String state,
            boolean dupe,
            long workedCount,
            Map<String, Object> lastQso
    ) {
    }

    public record QsoFilter(
            String callsign,
            String band,
            String mode,
            LocalDateTime start,
            LocalDateTime end,
            String qslSent,
            String qslRcvd,
            Long operatorId,
            String keyword,
            int page,
            int size,
            String sort,
            /** 电子 QSL 发卡用：true = 隐藏 QSO 日志里已发卡（QSL_SENT=Y）的记录 */
            Boolean hideCardSent
    ) {
    }
}
