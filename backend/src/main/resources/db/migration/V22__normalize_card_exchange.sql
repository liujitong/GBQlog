-- 收发往来账状态统一：老版本 card 表用 0/1，旧导入原样带进来；
-- 1.19 起统一为 N/Y（与 QSL 卡片的 ADIF 口径一致），避免界面把 1 显示成「未收到」。
UPDATE card_exchange SET receive = CASE WHEN receive IN ('1', 'Y') THEN 'Y' ELSE 'N' END;
UPDATE card_exchange SET send = CASE WHEN send IN ('1', 'Y') THEN 'Y' ELSE 'N' END;