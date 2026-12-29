package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("qsl_card")
public class QslCard {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String qslNo;
    private Long logbookId;
    private Long qsoId;
    private String direction;
    private String status;
    private String contactCallsign;
    private Long operatorUserId;
    /** 卡片图片库编号（qsl_image.code）；有编号时 imageUrl 由后端带出 */
    private String imageCode;
    private String imageUrl;
    /** 电子卡所用邮件模板 id；实体卡为空。 */
    private Long eqslTemplateId;
    private String mailWay;
    private String mailNo;
    private String trackingNo;
    private LocalDateTime sentAt;
    private LocalDateTime receivedAt;
    private LocalDateTime signedAt;
    /** 卡片递送方式（ADIF QSL_SENT_VIA / QSL_RCVD_VIA：B=bureau D=direct E=electronic M=manager） */
    private String qslVia;
    /** 签收人（对方呼号或代收人） */
    private String signedBy;
    private String note;
    private String legacyQslNo;
    private String emailTo;
    private LocalDateTime emailSentAt;
    private Boolean emailBounced;
    /** 关联的 QSO 列表（不落库，由 qsl_card_qso 带出）。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private List<Long> qsoIds;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Integer qsoCount;
    /** 列表展示：实体卡/电子卡/缺失/失效。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String faceKind;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String faceState;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String faceIssue;
    /** 卡面库中的自定义名称（列表展示用）。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String imageName;
    /** 首条关联 QSO 的完整视图（列表按 QSO 日志风格展示用，不落库）。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private xyz.mlxkj.gbqlog.dto.QsoDtos.QsoView qso;
    /** 无关联 QSO 的独立卡片：按收件呼号解析出的 DXCC 与下一级地区（列表呼号徽标展示用）。 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactCountry;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactCountryZh;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactCountryEn;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactFlag;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactFlagIso2;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactSubdivision;
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String contactSubdivisionEn;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
