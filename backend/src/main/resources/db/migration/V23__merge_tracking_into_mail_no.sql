-- 邮件号 / 运单号本质是同一个「寄件单号」，老版本也只有一个 mail_no。
-- 1.21 起统一存 mail_no；tracking_no 仅作历史兼容列，迁移后清空。
UPDATE qsl_card
SET mail_no = tracking_no
WHERE (mail_no IS NULL OR mail_no = '')
  AND tracking_no IS NOT NULL AND tracking_no <> '';

UPDATE qsl_card SET tracking_no = NULL WHERE tracking_no IS NOT NULL;