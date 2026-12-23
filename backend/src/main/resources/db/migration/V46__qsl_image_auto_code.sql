-- 卡片图片库编号改为系统生成（IMG+时间+随机），旧库保留已有编号/引用关系；
-- 旧记录没有自定义名称的，用原编号回填为名称；名称之后由用户自定义。
UPDATE qsl_image SET name = code WHERE name IS NULL OR TRIM(name) = '';

-- 卡片引用的 image_code 与旧图片库 code 保持不变，确保 241101 等历史修复路径继续可用。
