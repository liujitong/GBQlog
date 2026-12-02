package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("spot")
public class Spot {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String source;
    private String spottedCall;
    private String spotter;
    /** Hz */
    private Long frequency;
    private String mode;
    @com.baomidou.mybatisplus.annotation.TableField("band")
    private String bandName;
    private String reference;
    private String comment;
    private LocalDateTime spottedAt;
    private LocalDateTime createdAt;
}
