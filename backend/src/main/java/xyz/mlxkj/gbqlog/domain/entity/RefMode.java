package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("ref_mode")
public class RefMode {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String category;
    private String defaultRst;
    private Boolean enabled;
}
