package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("lotw_run_log")
public class LotwRunLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String runType;
    private String status;
    private Integer itemCount;
    private String message;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
