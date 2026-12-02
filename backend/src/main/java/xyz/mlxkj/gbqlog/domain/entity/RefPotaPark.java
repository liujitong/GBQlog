package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ref_pota_park")
public class RefPotaPark {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String reference;
    private String name;
    private Boolean active;
    private Double latitude;
    private Double longitude;
    private LocalDateTime updatedAt;
}