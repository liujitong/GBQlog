package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * LoTW 证书（.p12 导入后的结果）。
 *
 * <p>{@code certPem} 是证书正文（可公开）；{@code keyPemEnc} 是 AES-GCM 加密后的
 * PKCS#8 私钥，仅用于本地签名，任何接口都不返回。</p>
 */
@Data
@TableName("lotw_cert")
public class LotwCert {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String callsign;
    private Integer dxcc;
    private String serial;
    private LocalDate qsoStartDate;
    private LocalDate qsoEndDate;
    private LocalDate dateCreated;
    private LocalDate dateExpires;
    private String certPem;
    private String keyPemEnc;
    private LocalDateTime lastUpload;
    private String lastUploadStatus;
    private String lastUploadMessage;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
