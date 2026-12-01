package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("ref_band")
public class RefBand {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private BigDecimal startMhz;
    private BigDecimal endMhz;
    private Boolean enabled;
}
