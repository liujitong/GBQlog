-- QSL 寄卡方式与邮寄方式拆分后的数据归位
-- 1) 历史「面交」曾写在 qsl_via=H 或 mail_way=HAND：
--    ADIF 没有面交，寄卡方式统一改 Direct(D)，面交落在邮寄方式 HAND。
UPDATE qsl_card SET qsl_via = 'D', mail_way = 'HAND'
WHERE qsl_via IN ('H', 'HAND') OR (mail_way = 'HAND' AND (qsl_via IS NULL OR qsl_via <> 'D'));

-- 2) 历史把卡片局写在 mail_way=BUREAU：归到寄卡方式 B，邮寄方式留空
UPDATE qsl_card SET qsl_via = 'B', mail_way = NULL
WHERE mail_way = 'BUREAU' AND (qsl_via IS NULL OR qsl_via = '');

-- 3) 历史 DIRECT 是旧“直邮（未细分）”：保留直邮，邮寄方式默认平信
UPDATE qsl_card SET qsl_via = 'D', mail_way = 'CN_POST_ORDINARY'
WHERE mail_way = 'DIRECT' AND (qsl_via IS NULL OR qsl_via = '');

-- 4) 非直邮的卡片不需要邮寄方式（卡片局/电子/管理员）
UPDATE qsl_card SET mail_way = NULL
WHERE qsl_via IN ('B', 'E', 'M') AND mail_way IN ('CN_POST_ORDINARY', 'CN_POST_REGISTERED', 'COURIER');