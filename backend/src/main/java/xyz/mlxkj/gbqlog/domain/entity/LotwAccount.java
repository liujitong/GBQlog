package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * LoTW 下载用的网站账号。
 *
 * <p>上传只认证书签名，不需要账号密码；下载 {@code lotwreport.adi} 才需要。
 * 密码以 AES-GCM 加密存储，接口只返回「是否已配置」。</p>
 */
@Data
@TableName("lotw_account")
public class LotwAccount {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String lotwLogin;
    private String lotwPasswordEnc;
    private LocalDateTime lastDownload;
    private String lastDownloadStatus;

    /** 定时自动上传：只上传「待上传」的 QSO，失败不影响下一次 */
    private Boolean autoUploadEnabled;
    private Integer autoUploadIntervalHours;
    private LocalDateTime lastAutoUploadAt;
    private String lastAutoUploadStatus;

    /** 定时下载确认结果 */
    private Boolean autoDownloadEnabled;
    private Integer autoDownloadIntervalHours;
    private LocalDateTime lastAutoDownloadAt;
    private String lastAutoDownloadStatus;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
