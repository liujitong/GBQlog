package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 微信小程序码短码映射：小程序码 scene 最多 32 字符，指向公开确认/签收链接令牌。
 */
@Data
@TableName("mp_link")
public class MpLink {

    @TableId(type = IdType.INPUT)
    private String code;
    /** QSO_CONFIRM / QSO_CARD / CARD_SIGN */
    private String targetType;
    private String targetToken;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
}