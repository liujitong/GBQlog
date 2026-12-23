package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * QSL 卡片图片库：一个编号对应一张卡面图，寄卡/收卡时按编号选图。
 *
 * <p>对应老版本的 {@code qsl} 表（qslno + 图床链接）；编号沿用人工习惯
 * （如 {@code 240701}），不再每张卡各存一份 URL。</p>
 */
@Data
@TableName("qsl_image")
public class QslImage {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 卡片编号，唯一；老数据直接用原来的 qslno */
    private String code;

    /** 展示名，缺省同编号 */
    private String name;

    private String imageUrl;

    private String note;

    @TableField(exist = false)
    private String faceState;
    @TableField(exist = false)
    private String faceIssue;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
