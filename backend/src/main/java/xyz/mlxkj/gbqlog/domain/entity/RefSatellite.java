package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ref_satellite")
public class RefSatellite {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private Integer noradId;
    private LocalDateTime updatedAt;
}