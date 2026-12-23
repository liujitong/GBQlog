-- QSL 卡面统一：记录电子卡所用邮件模板，回填历史电子卡模板背景图。
-- 实体卡缺失卡面不自动猜测，保留给管理员在「卡面巡检」逐条补图。
ALTER TABLE qsl_card ADD COLUMN eqsl_template_id BIGINT;

UPDATE qsl_card SET image_code = NULL WHERE image_code = '';
UPDATE qsl_card SET image_url = NULL WHERE image_url = '';

-- 历史电子卡按 note 标记识别；取最近一个带背景图的模板回填（若 204/205/206 已被运维补过则保留原值）。
UPDATE qsl_card
   SET image_url = (SELECT t.background_url FROM eqsl_template t
                     WHERE t.background_url IS NOT NULL AND t.background_url <> ''
                     ORDER BY t.id DESC LIMIT 1),
       eqsl_template_id = (SELECT t.id FROM eqsl_template t
                            WHERE t.background_url IS NOT NULL AND t.background_url <> ''
                            ORDER BY t.id DESC LIMIT 1)
 WHERE (image_code IS NULL OR image_code = '')
   AND (image_url IS NULL OR image_url = '')
   AND note LIKE '%电子 QSL%';

-- 已带模板背景 URL 的电子卡，按 URL 关联回模板 id（保留历史快照 URL）。
UPDATE qsl_card
   SET eqsl_template_id = (SELECT t.id FROM eqsl_template t
                            WHERE t.background_url = qsl_card.image_url
                            ORDER BY t.id LIMIT 1)
 WHERE (image_code IS NULL OR image_code = '')
   AND eqsl_template_id IS NULL
   AND image_url IS NOT NULL AND image_url <> '';
