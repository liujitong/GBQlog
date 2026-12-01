package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("logbook")
public class Logbook {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long stationId;
    /**
     * 归属的执照呼号本体（如 {@code N0CALL}），不带任何前后缀。
     *
     * <p>一个呼号只对应一本日志簿；前后缀是台站上的配置，
     * 只在 QSO 落库拼 {@code station_callsign} 时才参与。</p>
     */
    private String callsign;
    private String name;
    private String description;
    private String visibility;
    /** 公开短链，Wavelog 兼容 API 的 logbook_check_* 按它定位日志簿 */
    private String publicSlug;
    private Long createdBy;
    private Integer qsoCount;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
