-- ---------- QSL 卡片图片库 + 邮寄方式规范化 ----------
--
-- 老版本用独立 qsl 表（qslno + 图床链接）管理卡片图片，寄卡时按编号选图；
-- 新版本此前把图片塞在每张卡的 image_url 里，无法复用。这里补回图片库，
-- 并把历史邮寄方式从 ADIF 单字母（B/D/E/M）改成可读的业务枚举。

CREATE TABLE IF NOT EXISTS qsl_image (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    code       VARCHAR(64)  NOT NULL,
    name       VARCHAR(128),
    image_url  VARCHAR(512) NOT NULL,
    note       VARCHAR(255),
    created_at DATETIME     NOT NULL,
    updated_at DATETIME     NOT NULL
);

CREATE UNIQUE INDEX uk_qsl_image_code ON qsl_image (code);

ALTER TABLE qsl_card ADD COLUMN image_code VARCHAR(64);

-- ADIF 单字母 → 业务枚举（老版本界面上的 B/D/E 就是这么来的）
UPDATE qsl_card SET mail_way = 'BUREAU'     WHERE mail_way = 'B';
UPDATE qsl_card SET mail_way = 'DIRECT'     WHERE mail_way = 'D';
UPDATE qsl_card SET mail_way = 'ELECTRONIC' WHERE mail_way = 'E';
UPDATE qsl_card SET mail_way = 'BUREAU'     WHERE mail_way = 'M';

-- 旧库导入的卡（qsl_no 以 LEGACY- 开头）来自老 mail 表，绝大多数是「中国邮政平信」，
-- 平信没有邮件号/运单号；之前被错误映射成了 B，这里纠正并清空单号。
UPDATE qsl_card
SET mail_way = 'CN_POST_ORDINARY', mail_no = NULL, tracking_no = NULL
WHERE qsl_no LIKE 'LEGACY-%'
  AND (mail_way IS NULL OR mail_way IN ('BUREAU', 'DIRECT', 'ELECTRONIC'));

-- 用历史卡片上的图床链接回填图片库（同一编号只建一条）
INSERT INTO qsl_image (code, name, image_url, note, created_at, updated_at)
SELECT legacy_qsl_no, legacy_qsl_no, MAX(image_url), '由历史 QSL 卡片导入', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM qsl_card
WHERE legacy_qsl_no IS NOT NULL AND legacy_qsl_no <> ''
  AND image_url IS NOT NULL AND image_url <> ''
GROUP BY legacy_qsl_no;

UPDATE qsl_card SET image_code = legacy_qsl_no
WHERE legacy_qsl_no IS NOT NULL AND legacy_qsl_no <> '' AND image_url IS NOT NULL;