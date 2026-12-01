-- =====================================================================
-- V4 · 历史数据规范化
--
-- 背景：
--   1. ADIF 的 BAND 枚举以「小写字母」结尾（20m / 2m / 70cm）。
--      旧版本 ADIF 导入使用了 upper(BAND)，把 20m 存成了 20M，
--      导出后不符合 ADIF 3.1.4 枚举，第三方软件可能拒收。
--   2. 卡片需求（card_need）沿用老版本 0/1/2 语义，
--      但早期公开页把它写成 ADIF 风格的 Y/N，需要归一到数值。
--
-- 注意：不要把 UPDATE 写成 `WHERE band <> LOWER(band)`。
--   MySQL 默认排序规则 utf8mb4_0900_ai_ci 不区分大小写，
--   该条件恒为假，一行都不会被订正。这里直接无条件 LOWER()，
--   幂等、可重复执行，也不依赖 H2 / MySQL 的排序规则差异。
-- =====================================================================

-- 1. 波段统一小写
UPDATE qso SET band = LOWER(band) WHERE band IS NOT NULL;

-- 2. 卡片需求归一到 0/1/2
UPDATE qso SET card_need = '1' WHERE UPPER(card_need) IN ('Y', 'YES');
UPDATE qso SET card_need = '0' WHERE UPPER(card_need) IN ('N', 'NO');
-- 其余无法识别的脏值置空，避免污染导出
UPDATE qso
SET card_need = NULL
WHERE card_need IS NOT NULL
  AND card_need NOT IN ('0', '1', '2');

-- 3. 收/发卡状态只允许 ADIF 的 Y/N/R/Q/I，统一大写
UPDATE qso SET qsl_sent = UPPER(qsl_sent) WHERE qsl_sent IS NOT NULL;
UPDATE qso SET qsl_rcvd = UPPER(qsl_rcvd) WHERE qsl_rcvd IS NOT NULL;
