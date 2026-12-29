package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    /** 操作人类型：USER 登录用户 / EXTERNAL 第三方接口（操作人显示 OUT）/ SYSTEM 后台任务 / PUBLIC 公开页游客。 */
    private String actorType;
    /** 真实账号：第三方操作人为 OUT 时在这里保留原账号。 */
    private String actorAccount;
    /** 使用端：WEB / ANDROID / MINIPROGRAM / API / WAVELOG / SYSTEM / UNKNOWN。 */
    private String clientType;
    private String clientVersion;
    private String action;
    private String entity;
    private String entityId;
    private String detail;
    private String ip;
    private String ipLocation;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
}
