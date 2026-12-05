-- 老卡片只记了图片编号；按编号回填最新图片 URL，避免预览显示无图
UPDATE qsl_card SET image_url = (SELECT i.image_url FROM qsl_image i WHERE i.code = qsl_card.image_code)
WHERE image_code IS NOT NULL AND image_code <> '';
