package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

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
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
