package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * QSO 主表。字段命名遵循 ADIF 3.1.4 常用标签，便于导入导出与外部工具互通。
 * 时间统一以 UTC 存储，界面按用户时区展示。
 */
@Data
@TableName("qso")
public class Qso {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long logbookId;
    private Long stationId;
    private Long operatorUserId;
    private String stationCallsign;
    private String operatorCallsign;
    private String callsign;
    /**
     * 波段。注意：{@code band} 是 OGNL 的位运算符关键字（bitwise AND），
     * 若走 MyBatis-Plus 默认的 NOT_NULL 策略会在生成的 SQL 里出现
     * <code>&lt;if test="band != null"&gt;</code> 而被 OGNL 解析失败，
     * 因此这里显式声明为 ALWAYS 策略，让列无条件出现在 INSERT/UPDATE 语句中。
     */
    @com.baomidou.mybatisplus.annotation.TableField(value = "band",
            insertStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS,
            updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String band;
    private BigDecimal freqMhz;
    private BigDecimal freqRxMhz;
    private String mode;
    private String submode;
    private LocalDateTime qsoTimeUtc;
    private String rstSent;
    private String rstRecv;
    private BigDecimal txPower;
    private BigDecimal rxPower;
    private String myGrid;
    private BigDecimal myLat;
    private BigDecimal myLon;
    private String grid;
    private BigDecimal lat;
    private BigDecimal lon;
    private Integer dxcc;
    private String country;
    private String cont;
    private Integer cqz;
    private Integer ituz;
    private String pfx;
    /** ADIF STATE：港澳台会写实体名（「中国香港」等），对外契约保持不变（R2） */
    private String state;
    /**
     * DXCC 实体之下一级地区的中文值：中国省级行政区（「江西省」）、日本呼号区（「关东」）。
     *
     * <p>updateStrategy=ALWAYS 是必须的：地区由呼号派生，改呼号后若新结果为空
     * （例如从 BG5IOW 改成 JA5ABC 又改成无法判定的呼号），默认的 NOT_NULL 策略
     * 会把 null 当成「不更新」，旧值就永远留在库里。QSO 的更新路径都是先 getEntity
     * 再整体写回，所以不会误清其它字段。</p>
     */
    @com.baomidou.mybatisplus.annotation.TableField(
            updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String subdivision;
    /** 地区英文值：Jiangxi / Kanto；港澳台与未覆盖实体为 null（同样 ALWAYS，理由见上） */
    @com.baomidou.mybatisplus.annotation.TableField(
            updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private String subdivisionEn;
    private String cnty;
    private String iota;
    private String sotaRef;
    private String potaRef;
    private String wwffRef;
    private String qslSent;
    private String qslSentVia;
    private LocalDate qslSentDate;
    private String qslRcvd;
    private String qslRcvdVia;
    private LocalDate qslRcvdDate;
    private String lotwSent;
    private String lotwRcvd;
    /** 最近一次成功上传到 LoTW 的时间 */
    private LocalDateTime lotwSentAt;
    private String eqslSent;
    private String eqslRcvd;
    private String contestId;
    private String srx;
    private String stx;
    private String propMode;
    private String satName;
    private String satMode;
    private String rig;
    private String antenna;
    /** 对方使用的天馈（ADIF 标准字段 ANTENNA；本方天馈见 antenna，导出为 MY_ANTENNA） */
    private String peerAntenna;
    private Long deviceId;
    private String name;
    private String qth;
    private String email;
    private String qslVia;
    private String remark;
    private String notes;
    private LocalDateTime confirmedAt;
    /** 确认来源：PUBLIC_LINK / MANUAL / IMPORT / LOTW / EQSL / LEGACY */
    private String confirmSource;
    /** 对方确认时留下的说明（ADIF 无标准字段，导出为 APP_GBQLOG_CONFIRM_NOTE） */
    private String confirmNote;
    /** 寄出卡被对方签收的时间（来卡是本人签收，只记 qsl_rcvd_date，不写这里） */
    private LocalDateTime signedAt;
    private String cardNeed;
    private Integer legacyId;
    private String extra;
    @TableLogic
    private Boolean deleted;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    /**
     * 卫星 QSO 的传播方式统一为 {@code SAT}。
     *
     * <p>只要填了卫星名，这次通联就是经卫星做的，{@code PROP_MODE} 必然是 SAT；
     * 导入/手输时经常只填 {@code SAT_NAME} 不填 {@code PROP_MODE}，LoTW 会因此
     * 把这条记录归到普通传播方式下，卫星统计也不对。这里统一兜底。</p>
     */
    public void normalizeSatellitePropMode() {
        if (satName != null && !satName.isBlank()) {
            propMode = "SAT";
        }
    }
}
