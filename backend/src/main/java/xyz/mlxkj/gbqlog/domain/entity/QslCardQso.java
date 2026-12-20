package xyz.mlxkj.gbqlog.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 一张卡片关联多条 QSO 的关联表。qsl_card.qso_id 仅保留首条兼容旧数据。 */
@Data
@TableName("qsl_card_qso")
public class QslCardQso {
    private Long cardId;
    private Long qsoId;
}
