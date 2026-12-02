package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ref_data_status")
public class RefDataStatus {
    @TableId
    private String dataType;
    private Long itemCount;
    private LocalDateTime lastUpdated;
    private String lastStatus;
}