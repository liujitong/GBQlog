package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 电子 QSL 图片模板：背景图 + 前端 canvas 布局 JSON。 */
@Data
@TableName("eqsl_template")
public class EqslTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerUserId;
    private String name;
    private String backgroundUrl;
    private String configJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}