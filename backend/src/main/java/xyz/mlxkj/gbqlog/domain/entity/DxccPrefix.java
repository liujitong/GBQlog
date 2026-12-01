package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("dxcc_prefix")
public class DxccPrefix {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String prefix;
    private String entityName;
    private Integer cqZone;
    private Integer ituZone;
    private String continent;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private BigDecimal utcOffset;
    private Integer dxccCode;
    private Boolean exactMatch;
}
