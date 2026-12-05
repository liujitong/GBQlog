package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("station")
public class Station {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerUserId;
    private Long callsignId;
    private String name;
    /** 执照呼号本体，不含前后缀（如 N0CALL）。日志簿按它归一本。 */
    private String baseCallsign;
    /** 呼号前缀，如 {@code 5} 或 {@code 5/}；留空表示不加 */
    private String callsignPrefix;
    /** 呼号后缀，如 {@code 5}、{@code P} 或 {@code /5}；留空表示不加 */
    private String callsignSuffix;
    /** 完整生效呼号 = 前缀 + 本体 + 后缀，由 {@link #baseCallsign} 等派生，落库时自动重算 */
    private String callsign;
    private String grid;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private String qth;
    private String address;
    private Integer dxcc;
    private String country;
    /** 展示用：DXCC 实体的标准中文名（不落库） */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String countryZh;
    /** 展示用：DXCC 实体英文名（不落库） */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String countryEn;
    /** 展示用：国旗 emoji（不落库） */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String flag;
    /** 展示用：国旗 ISO 二字码，小写（不落库） */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String flagIso2;
    private Integer cqZone;
    private Integer ituZone;
    /** 省/州（LoTW 的 CN_PROVINCE / US_STATE 等，参与签名串） */
    private String state;
    /** IOTA 编号（如 AS-131） */
    private String iota;
    /** POTA 激活编号，如 CN-0954；使用该台站的 QSO 自动继承 */
    private String potaRef;

    /** 该台站默认使用的设备（device.id） */
    private Long defaultDeviceId;
    /** 该台站默认天线 */
    private String defaultAntenna;
    /** 该台站默认功率（W） */
    private java.math.BigDecimal defaultPowerWatts;

    public String getPotaRef() { return potaRef; }
    public void setPotaRef(String potaRef) { this.potaRef = potaRef; }
    private String note;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
