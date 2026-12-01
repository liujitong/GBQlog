-- ============================================================
-- Wavelog 兼容 API：日志簿公开短链
--
-- 目的：让 WLGate / WSJT-X 插件 / N1MM / 各类第三方记录软件
-- 用「Wavelog 原样配置」直接对接 GBQlog —— 地址填
--   http://<host>/index.php/api
-- 即可，无需改客户端代码。
--
-- 密钥本身复用已有的 api_token 表（SHA-256 哈希存储 + X-API-Token 鉴权），
-- 不再新建 api_key 表；权限用 scopes 表达：
--   qso:read  只读（导出、统计、查询）
--   qso:write 读写（可导入 QSO），对应 Wavelog 的 rw
--
-- 这里只补 Wavelog 的 logbook_check_callsign / logbook_check_grid
-- 需要的「公开短链」——它们按短链而不是 id 定位日志簿。
-- ============================================================

ALTER TABLE logbook ADD COLUMN public_slug VARCHAR(32);
UPDATE logbook SET public_slug = CONCAT('lb', id) WHERE public_slug IS NULL;
CREATE UNIQUE INDEX uk_logbook_public_slug ON logbook (public_slug);
