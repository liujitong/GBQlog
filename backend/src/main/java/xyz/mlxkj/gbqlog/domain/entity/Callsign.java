package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("callsign")
public class Callsign {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String callsign;
    private Long userId;
    private Boolean verified;
    /** 呼号级 QSL 通信地址：该呼号下所有台站共用 */
    private String qslName;
    private String qslAddress;
    private String qslTelephone;
    private String qslZipCode;
    private String qslCountry;
    private String qslProvince;
    private String qslCity;
    @com.baomidou.mybatisplus.annotation.TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createdAt;
}
