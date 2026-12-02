package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("lotw_station_mismatch")
public class LotwStationMismatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long qsoId;
    private String reportStationCall;
    private String currentStationCall;
    private String reportCall;
    private String band;
    private String mode;
    private LocalDateTime qsoTimeUtc;
    private LocalDate qslDate;
    private String grid;
    private LocalDateTime createdAt;
}
