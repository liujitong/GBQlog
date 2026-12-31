# GBQlog 微信小程序（游客端）

面向访客的原生微信小程序，**不含登录与后台管理**，只提供三类能力：

1. **公开日志**：浏览公开日志簿、呼号前缀/波段/模式筛选、近期 QSL 收发统计、分页加载；通联卡片在呼号右侧展示旗帜、DXCC 实体与下一级地区（中国省份 / 日本呼号区等）。
2. **扫码/链接入口**：识别现有网页二维码中的确认/签收链接，或粘贴链接打开。
3. **确认与签收**：通联确认（含 RST、天馈、卡片需求、地址索取）与 QSL 卡片签收（QSO 视角与独立卡片视角），以及后台生成的小程序码落地页；确认/签收页呼号旁同样展示旗帜、DXCC 与地区。

## 目录

```
wx_miniprogram/
├─ app.js / app.json / app.wxss
├─ config.js                 API 地址（其他部署改这里）
├─ project.config.json       小程序 AppID 与项目配置（开源默认占位 touristappid）
├─ utils/                    api / format / link（纯函数可单测）
├─ pages/
│  ├─ index/                 公开日志
│  ├─ scan/                  扫码 / 粘贴链接
│  ├─ gateway/               小程序码 scene 解析与跳转
│  ├─ confirm/               通联确认 / 卡片签收（QSO 视角）
│  └─ card-sign/             独立 QSL 卡片签收
└─ tests/miniprogram.test.mjs
```

## 其他部署 / 二次构建

- `config.js` 的 `apiBase` 改成自己的 GBQlog 站点地址（必须 HTTPS，并在微信公众平台「开发管理 → 开发设置 → 服务器域名」登记 request 合法域名）。
- `project.config.json` 的 `appid` 换成自己的小程序 AppID（导入微信开发者工具时选择对应小程序，工具会自动写入）；源码内不含任何 AppSecret，本地 `project.private.config.json` 不入库。
- 调试时可临时在 Storage 写入 `gbq_api_base` 覆盖地址，或在微信开发者工具勾选「不校验合法域名」。
- 审计使用端（1.82.0）：`utils/api.js` 的所有请求携带 `X-GBQ-Client: miniprogram` 与 `X-GBQ-Client-Version: config.clientVersion`（当前 `1.83.0`）；其他部署者升级小程序时同步修改 `config.js` 的 `clientVersion` 即可。
- 本地校验（无需微信开发者工具）：`node --test tests/miniprogram.test.mjs`。

## 小程序码（可选）

- 不配置也能用：小程序自带「扫码/粘贴链接」，可以识别现有网页二维码。
- 配置后后台二维码弹窗默认展示小程序码，配置开关与相关凭据启用且生成成功时，通联确认/QSL 签收弹窗的打印按钮可直接打印小程序码（按钮显示「打印小程序码」）；未配置或生成失败时回退网页二维码（按钮显示「打印网页二维码」）。
  - 后端配置项：`GBQLOG_WX_MP_APP_ID`、`GBQLOG_WX_MP_APP_SECRET`（也可写 `gbqlog.wechat.mini-program.*`），落地页默认 `pages/gateway/gateway`，默认环境 `release`；1.83.0 起可直接在 Web 管理端「系统管理 → 微信小程序」修改这些配置、生码尺寸与体验版/开发版并测试生码，保存后立即生效，数据库配置优先于环境变量。
  - 后台接口：`POST /api/qso/{id}/miniprogram-code`、`POST /api/qsl/{id}/miniprogram-code`；解析接口：`GET /api/public/mp/resolve?scene=...`。
  - 部署前需确认小程序已发布且包含 `pages/gateway/gateway` 页面，否则微信接口会拒绝生成（`check_path=false` 仅跳过路径校验，扫码后仍需线上版本存在该页面）。
- 微信内自动跳转（1.83.0）：在 Web 管理端开启「微信内自动打开小程序」后，用微信打开公开通联确认/卡片签收链接时，网页会通过后端生成 URL Link 自动跳转到小程序的 pages/confirm/confirm 或 pages/card-sign/card-sign；微信接口生成失败或用户点击「留在网页版」时继续使用网页版（?web=1 可强制留在网页）。需注意 URL Link 要求小程序已发布且为国内非个人主体，nv_version 仅在微信外打开时生效。