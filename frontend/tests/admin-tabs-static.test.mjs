import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const admin = fs.readFileSync(path.join(root, 'src/views/AdminView.vue'), 'utf8')
const resources = fs.readFileSync(path.join(root, 'src/views/ResourcesView.vue'), 'utf8')
const eqsl = fs.readFileSync(path.join(root, 'src/views/QslEmailView.vue'), 'utf8')
const qsoList = fs.readFileSync(path.join(root, 'src/views/QsoListView.vue'), 'utf8')
const importExport = fs.readFileSync(path.join(root, 'src/views/ImportExportView.vue'), 'utf8')
const router = fs.readFileSync(path.join(root, 'src/router/index.js'), 'utf8')
const layout = fs.readFileSync(path.join(root, 'src/layouts/AppLayout.vue'), 'utf8')
const qslView = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
const publicLog = fs.readFileSync(path.join(root, 'src/views/PublicLogView.vue'), 'utf8')

/**
 * 回归测试：1.52.0 的页面能正常渲染，但模板引用的处理器在 <script setup> 中不存在，
 * 导致 onMounted -> loadUsers() 直接 ReferenceError，/api/admin/users 与 /api/callsigns
 * 请求根本不发出。构建阶段不会检查模板事件处理器，所以这里做静态契约检查。
 */
test('AdminView 用户管理/呼号管理所需的处理器与页签都存在', () => {
  for (const fn of [
    'loadAdminCallsigns', 'addAdminCallsign', 'removeAdminCallsign',
    'openAdminTransfer', 'searchAdminTransferUsers', 'doAdminTransfer'
  ]) {
    assert.match(admin, new RegExp(`(?:async\\s+)?function\\s+${fn}\\b`), `缺少处理器 ${fn}`)
  }
  assert.match(admin, /label="用户管理"/, '缺少用户管理页签')
  assert.match(admin, /label="呼号管理"/, '缺少呼号管理页签')
  assert.match(admin, /loadAdminCallsigns\(\)/, '用户管理/呼号管理列表未触发加载')
  assert.match(admin, /api\.get\('\/callsigns'\)/, '呼号列表接口未调用')
  assert.match(admin, /api\.get\('\/admin\/users'/, '用户列表接口未调用')
  assert.match(admin, /lang: templateLang\.value/, '邮件模板保存未携带当前语言')
  assert.match(admin, /t\.subjectEn = templateForm\.value\.subject/, '英文模板保存后未更新本地缓存')
})

test('ResourcesView 呼号页只保留 QSL 地址维护，折叠按钮处理器存在', () => {
  for (const fn of [
    'toggleStationArchive', 'toggleDeviceArchive',
    'openQslAddress', 'saveQslAddress', 'canEditCallsignAddress'
  ]) {
    assert.match(resources, new RegExp(`(?:async\\s+)?function\\s+${fn}\\b`), `缺少处理器 ${fn}`)
  }
  assert.match(resources, /qsl-address/, '缺少 QSL 地址保存调用')
  assert.doesNotMatch(resources, /呼号前后缀说明/, '呼号前后缀说明应已移除')
  assert.doesNotMatch(resources, /添加呼号/, '资源页不应再有添加呼号权限')
})

test('电子 QSL 图片模板提供完整字段并带频率/邮件语言', () => {
  for (const key of ['qsoFreqMhz', 'qsoEmail', 'qsoName', 'qsoOperatorName', 'qsoLotwSent', 'qsoDevicePower', 'myAntenna']) {
    assert.match(eqsl, new RegExp(`key: '${key}'`), `电子QSL字段缺少 ${key}`)
  }
  assert.match(eqsl, /form\.lang/, '电子QSL发送表单缺少邮件语言选择')
  assert.match(eqsl, /邮件语言/, '电子QSL发送表单缺少邮件语言标签')
})


test('手动 QSO 新增/编辑必须提交所选 stationId', () => {
  assert.match(qsoList, /stationId: form\.stationId/, 'QSO 保存 payload 缺少 stationId')
  assert.match(qsoList, /stationId: data\.stationId/, '编辑 QSO 时未回填 stationId')
})


test('收卡支持不关联 QSO，公开日志簿卡片动态已脱敏', () => {
  assert.match(qslView, /openIncomingCard/, '缺少不关联 QSO 的收卡入口')
  assert.match(qslView, /新增收卡/, '收卡按钮缺失')
  assert.match(publicLog, /logbooks\/\$\{currentId\.value\}\/cards/, '公开日志簿未加载卡片动态')
  assert.match(publicLog, /呼号已脱敏/, '公开卡片缺少脱敏提示')
})


test('电子 QSL 邮件发送渲染图，卡片记录使用模板背景 URL', () => {
  assert.match(eqsl, /sendCanvasEl\.value\.toDataURL\('image\/png'\)/, '邮件应发送渲染图')
  assert.doesNotMatch(eqsl, /imageUrlToDataUrl/, '不应再读取背景原图作为邮件图')
})


test('编辑 QSO 时保留未暴露字段与台站显示', () => {
  for (const key of ['lotwRcvd: form.lotwRcvd', 'qslSentVia: form.qslSentVia',
    'email: form.email', 'lat: form.lat === \'\' ? null', 'stationId: form.stationId']) {
    assert.ok(qsoList.includes(key), `QSO payload 缺少 ${key}`)
  }
  assert.match(qsoList, /label="台站"/, 'QSO 列表缺少台站列')
})


test('系统更新允许选择 GitHub/Gitee 源', () => {
  assert.match(admin, /updateSource/, '缺少更新源状态')
  assert.match(admin, /value="gitee"/, '缺少 Gitee 选项')
  assert.match(admin, /source: updateSource\.value/, '更新请求未携带源')
})


test('响应式外壳与移动端 QSO 卡片流', () => {
  const layout = fs.readFileSync(path.join(root, 'src/layouts/AppLayout.vue'), 'utf8')
  const mainCss = fs.readFileSync(path.join(root, 'src/styles/main.css'), 'utf8')
  assert.match(layout, /mobile-nav/, '缺少移动端底部导航')
  assert.match(layout, /sidebar-mask/, '缺少移动端抽屉遮罩')
  assert.match(qsoList, /mobile-qso-list/, '缺少移动端 QSO 卡片流')
  assert.match(mainCss, /@media \(max-width: 640px\)/, '缺少手机断点')
})


test('1.71 配置迁移、审计导出与页面拆分', () => {
  assert.match(admin, /migration\/config\/export/, '缺少配置导出接口')
  assert.match(admin, /migration\/config\/import/, '缺少配置导入接口')
  assert.match(admin, /audit\/export/, '缺少审计导出')
  assert.match(admin, /邮件模板/, '缺少邮件模板独立页')
  assert.match(admin, /运行状态/, '缺少运行状态页')
  assert.match(importExport, /accept="\.adi,\.adif,\.txt"/, '导入应只接受 ADIF')
  assert.doesNotMatch(importExport, /qlog\.db|QLog/, '不应再支持 QLog')
})

test('1.79.1 ADIF 导入导出迁移至第三方数据管理 → 导入/导出', () => {
  assert.match(layout, /index="\/import-export"[^>]*>导入\/导出</, '第三方数据管理缺少导入/导出菜单')
  assert.match(router, /path: 'import-export'/, '缺少导入/导出路由')
  assert.match(importExport, /adif\/export-fields/, '缺少 ADIF 字段目录加载')
  assert.match(importExport, /adif\/export/, '缺少 ADIF 导出请求')
  assert.match(importExport, /qso\/export/, '缺少 CSV 导出请求')
  assert.match(importExport, /adif\/import/, '缺少 ADIF 导入请求')
  assert.doesNotMatch(qsoList, /importVisible/, 'QSO 页不应再保留导入弹窗')
  assert.doesNotMatch(qsoList, /exportVisible/, 'QSO 页不应再保留导出弹窗')
})


test('1.74 审计 IP 悬停、System/local 与导出范围', () => {
  assert.match(admin, /auditIpFull/, '缺少 IP 悬停完整内容')
  assert.match(admin, /auditExportDays/, '缺少最近天数导出')
  assert.match(admin, /auditExportLimit/, '缺少最近条数导出')
  assert.match(admin, /ip-cell/, '缺少 IP 省略样式')
})


test('1.75 LoTW 逐条台站、一致性检查与折叠台站/设备编辑', () => {
  const lotw = fs.readFileSync(path.join(root, 'src/views/LotwView.vue'), 'utf8')
  assert.match(lotw, /row\.targetStationId/, '缺少逐条台站选择')
  assert.match(lotw, /把所选 \{\{ selectedMismatches\.length \}\} 条全部设为该台站/, '缺少批量二次确认入口')
  assert.match(lotw, /station-grid-consistency/, '缺少台站一致性检查')
  assert.match(lotw, /网格不一致/, '缺少网格不一致提示')
  assert.match(qsoList, /archivedStation/, '缺少折叠台站显示')
  assert.match(qsoList, /archivedDevice/, '缺少折叠设备显示')
  assert.match(qsoList, /该\$\{kind\}已被折叠/, '缺少折叠提示文案')
})


test('1.76 通联距离统计与字段选择', () => {
  const statsView = fs.readFileSync(path.join(root, 'src/views/StatsView.vue'), 'utf8')
  assert.match(statsView, /通联距离/, '缺少距离统计面板')
  assert.match(statsView, /distanceFields/, '缺少可选字段')
  assert.match(statsView, /约等于赤道/, '缺少赤道圈数')
  assert.match(statsView, /最远通联/, '缺少最远距离')
  assert.match(qsoList, /row\.distanceKm/, 'QSO 列表缺少距离')
})


test('1.76.2 网格统计替代VUCC', () => {
  const statsView = fs.readFileSync(path.join(root, 'src/views/StatsView.vue'), 'utf8')
  const homeView = fs.readFileSync(path.join(root, 'src/views/HomeView.vue'), 'utf8')
  assert.match(statsView, /网格统计/, '统计页应显示网格统计')
  assert.doesNotMatch(statsView, /VUCC/, '统计页不应再出现 VUCC')
  assert.match(homeView, /grids4: \{ label: '网格统计'/, '首页指标应使用网格统计')
  assert.doesNotMatch(homeView, /VUCC 网格/, '首页不应再出现 VUCC 网格')
})


test('1.77 QSL 卡面统一与未发卡筛选', () => {
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  const email = fs.readFileSync(path.join(root, 'src/views/QslEmailView.vue'), 'utf8')
  assert.match(qsl, /仅显示未发送卡片的通联记录/, '缺少未发卡 QSO 复选框')
  assert.match(qsl, /hideCardSent: qsoHideCardSent\.value/, '搜索未传 hideCardSent')
  assert.match(qsl, /cardType: 'PHYSICAL'/, '缺少实体卡来源')
  assert.match(qsl, /cardType: 'ELECTRONIC'/, '缺少电子卡来源')
  assert.match(qsl, /eqslTemplateId/, '缺少电子模板')
  assert.match(qsl, /卡面巡检/, '缺少卡面巡检入口')
  assert.match(qsl, /卡面缺失/, '缺少卡面缺失提示')
  assert.match(qsl, /face\/upload/, '缺少重新上传卡面入口')
  assert.match(qsl, /qsl-face\/migrate-legacy/, '缺少遗留外链迁移')
  assert.match(email, /当前电子 QSL 模板未设置背景图/, '缺少模板无背景图提示')
})

test('1.78 卡面编号系统生成、名称自定义', () => {
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  assert.doesNotMatch(qsl, /v-model="imageForm\.code"/, '图片表单不应允许手填编号')
  assert.match(qsl, /系统自动生成/, '缺少系统生成编号提示')
  assert.match(qsl, /自定义名称/, '缺少自定义名称输入')
  assert.match(qsl, /row\.imageName \|\| row\.imageCode/, '卡片列表应优先展示自定义名称')
})

test('1.79.2 QSL 收发管理改版为 QSO 日志表格风格', () => {
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  assert.match(qsl, /qsl-desktop-table/, '缺少 QSO 风格桌面表格')
  assert.match(qsl, /class="row-actions"/, '缺少圆形图标操作列')
  assert.match(qsl, /circle size="small"/, '操作按钮应为圆形')
  assert.match(qsl, /CountryTag :item="row\.qso"/, '寄卡表应展示 DXCC')
  assert.match(qsl, /rstText\(row\.qso\)/, '寄卡表应展示 RST')
  assert.match(qsl, /qthText\(row\.qso\)/, '寄卡表应展示 QTH')
  assert.match(qsl, /@row-dblclick="openReceivedDetail"/, '收卡表应支持双击打开详情')
  assert.doesNotMatch(qsl, /这里只管理寄出的卡片/, '应移除冗长说明文案')
})

test('1.80.0 二维码弹窗接入小程序码，并保留网页二维码回退', () => {
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  const mpUtil = fs.readFileSync(path.join(root, 'src/utils/miniprogram.js'), 'utf8')
  assert.match(mpUtil, /\.post\(path, body, \{ silent: true \}\)/, '小程序码请求失败应静默回退')
  assert.match(qsl, /cardMpImage/, 'QSL 签收弹窗缺少小程序码状态')
  assert.match(qsl, /miniprogram-code/, 'QSL 签收弹窗未调用小程序码接口')
  assert.match(qsl, /网页二维码/, 'QSL 签收弹窗应保留网页二维码切换')
  assert.match(qsl, /fetchMiniProgramCode\(`\/qsl\/\$\{row\.id\}\/miniprogram-code`\)/, 'QSL 签收弹窗未请求小程序码')
  assert.match(qsl, /cardQrMode === 'mp' && cardMpImage/, '缺少小程序码展示条件')
  assert.match(qsl, /v-else-if="cardSignImage"/, '缺少网页二维码回退')
  assert.match(qsl, /isMiniProgramEnabled\(\)/, 'QSL 弹窗未检查小程序配置开关')
})

test('1.80.1 手机端 QSO 卡片呼号旁展示国旗与 DXCC', () => {
  assert.match(qsoList, /class="mobile-qso-call"/, '手机端 QSO 卡片缺少呼号信息组')
  assert.match(
    qsoList,
    /<div class="mobile-qso-call">\s*<b class="mono">\{\{ row\.callsign \}\}<\/b>[\s\S]*?<CountryTag[\s\S]*?:item="row"[\s\S]*?class="mobile-qso-country"/,
    '手机端 QSO 卡片呼号旁未展示国旗与 DXCC'
  )
  assert.match(qsoList, /\.mobile-qso-country\s*\{/, '缺少手机端 DXCC 展示样式')
  assert.match(qsoList, /\.mobile-qso-country :deep\(\.country-text\)/, '缺少长实体名截断样式')
  assert.match(qsoList, /mobile-qso-region/, '手机端 QSO 卡片缺少地区展示')
})

test('1.80.3 手机端所有呼号展示旗帜、DXCC 与地区', () => {
  assert.match(qsoList, /class="mobile-qso-dxcc"[\s\S]*?mobile-qso-region/, 'QSO 手机卡片应展示地区')
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  assert.match(qsl, /class="qmc-call-main"[\s\S]*?<CountryTag[\s\S]*?:item="row\.qso"[\s\S]*?qmc-region/, '寄卡手机卡片应在呼号旁展示旗帜与地区')
  assert.match(qsl, /class="qmc-call-main"[\s\S]*?<CountryTag[\s\S]*?:item="row"[\s\S]*?qmc-region/, '收卡手机卡片应在呼号旁展示旗帜与地区')
  const publicLog = fs.readFileSync(path.join(root, 'src/views/PublicLogView.vue'), 'utf8')
  assert.match(publicLog, /class="pmc-dxcc"[\s\S]*?<CountryTag[\s\S]*?:item="row"[\s\S]*?pmc-region/, '公开日志手机卡片应展示旗帜与地区')
  const publicQso = fs.readFileSync(path.join(root, 'src/views/PublicQsoView.vue'), 'utf8')
  assert.match(publicQso, /class="call-dxcc"[\s\S]*?<CountryTag[\s\S]*?:item="qso"[\s\S]*?call-region/, '通联确认页呼号旁应展示旗帜与地区')
  const publicCard = fs.readFileSync(path.join(root, 'src/views/PublicCardView.vue'), 'utf8')
  assert.match(publicCard, /class="mono call-with-dxcc"[\s\S]*?<CountryTag[\s\S]*?:item="contactItem"/, '卡片签收页收件呼号旁应展示旗帜与地区')
  const miniIndex = fs.readFileSync(path.join(root, '..', 'wx_miniprogram/pages/index/index.wxml'), 'utf8')
  assert.match(miniIndex, /class="qso-id"[\s\S]*?qso-dxcc/, '小程序公开日志卡片应在呼号旁展示旗帜、DXCC 与地区')
  const miniFormat = fs.readFileSync(path.join(root, '..', 'wx_miniprogram/utils/format.js'), 'utf8')
  assert.match(miniFormat, /function dxccText/, '小程序缺少旗帜与 DXCC 文案工具')
})

test('1.80.2 管理端系统更新弹窗展示下载进度与当前操作', () => {
  assert.match(admin, /<el-dialog\s+v-model="updateDialog"[\s\S]*?title="系统更新"/, '缺少系统更新进度弹窗')
  assert.match(admin, /update-progress-head/, '缺少更新进度头部')
  assert.match(admin, /updatePercent/, '缺少更新百分比')
  assert.match(admin, /updateSteps/, '缺少更新步骤条')
  assert.match(admin, /updatePhase/, '缺少当前操作展示')
  assert.match(admin, /formatBytes\(updateDownloadedBytes/, '缺少已下载/总字节展示')
  assert.match(admin, /formatSpeed\(updateSpeedBps/, '缺少下载速度展示')
  assert.match(admin, /formatEta\(updateEtaSeconds/, '缺少剩余时间展示')
  assert.match(admin, /downloadedBytes/, '未读取后端 downloadedBytes')
  assert.match(admin, /speedBps/, '未读取后端 speedBps')
  assert.match(admin, /etaSeconds/, '未读取后端 etaSeconds')
})

test('1.82.0 操作审计区分 OUT 与使用端，二维码支持打印小程序码', () => {
  assert.match(admin, /row\.actorType === 'EXTERNAL'/, '审计操作人缺少第三方 OUT 展示')
  assert.match(admin, />OUT</, '第三方操作人应显示为 OUT')
  assert.match(admin, /auditClientLabel\(row\.clientType\)/, '审计缺少使用端列')
  assert.match(admin, /auditClientOptions/, '审计缺少使用端筛选选项')
  assert.match(admin, /MINIPROGRAM/, '审计使用端应包含微信小程序')
  assert.match(admin, /clientType: auditClient\.value/, '审计查询未携带使用端筛选')
  assert.match(qsoList, /qr-print-sheet/, 'QSO 打印缺少独立打印区域')
  assert.match(qsoList, /打印小程序码/, 'QSO 二维码打印应允许打印小程序码')
  assert.match(qsoList, /qrMode\.value === 'mp' && qrMpImage\.value \? qrMpImage\.value : qrImage\.value/, 'QSO 打印应根据当前选择切换小程序码/网页码')
  const qsl = fs.readFileSync(path.join(root, 'src/views/QslView.vue'), 'utf8')
  assert.match(qsl, /qr-print-sheet/, 'QSL 打印缺少独立打印区域')
  assert.match(qsl, /printCardQr/, 'QSL 签收弹窗缺少打印按钮处理')
  assert.match(qsl, /打印小程序码/, 'QSL 二维码打印应允许打印小程序码')
  assert.match(qsl, /cardQrMode\.value === 'mp' && cardMpImage\.value \? cardMpImage\.value : cardSignImage\.value/, 'QSL 打印应回退网页二维码')
  const apiSource = fs.readFileSync(path.join(root, 'src/api/index.js'), 'utf8')
  assert.match(apiSource, /X-GBQ-Client/, 'Web 请求未携带使用端标识')
  assert.match(apiSource, /X-GBQ-Client-Version/, 'Web 请求未携带版本标识')
  const androidApi = fs.readFileSync(path.join(root, '..', 'android/app/src/main/java/xyz/mlxkj/gbqlog/admin/data/ApiClient.kt'), 'utf8')
  assert.match(androidApi, /X-GBQ-Client", "android"/, 'Android 请求未携带使用端标识')
  assert.match(androidApi, /BuildConfig\.VERSION_NAME/, 'Android 请求未携带版本标识')
  const miniApi = fs.readFileSync(path.join(root, '..', 'wx_miniprogram/utils/api.js'), 'utf8')
  assert.match(miniApi, /X-GBQ-Client': 'miniprogram'/, '小程序请求未携带使用端标识')
})

test('1.83.0 网页端配置微信小程序并在微信内自动跳转小程序', () => {
  assert.match(admin, /label="微信小程序"/, '缺少微信小程序配置页签')
  assert.match(admin, /admin\/miniprogram-settings/, '缺少小程序设置接口调用')
  assert.match(admin, /loadMiniProgram\(\)/, '小程序配置未加载')
  assert.match(admin, /saveMiniProgram/, '缺少小程序配置保存')
  assert.match(admin, /testMiniProgram/, '缺少测试生码')
  assert.match(admin, /微信内自动打开小程序/, '缺少微信内自动跳转开关')
  assert.match(admin, /小程序码尺寸/, '缺少生码尺寸配置')
  assert.match(admin, /生码环境/, '缺少生码环境配置')
  assert.match(admin, /生码落地页/, '缺少生码落地页配置')
  assert.match(admin, /清除已保存的 AppSecret/, '缺少清除数据库 AppSecret 的入口')
  const mpUtil = fs.readFileSync(path.join(root, 'src/utils/miniprogram.js'), 'utf8')
  assert.match(mpUtil, /export function isWechatBrowser/, '缺少微信内置浏览器识别')
  assert.match(mpUtil, /fetchWechatMiniProgramEntry/, '缺少小程序直达链接请求')
  assert.match(mpUtil, /wxaurl\\\.cn/, '未校验官方小程序直达域名')
  const publicQso = fs.readFileSync(path.join(root, 'src/views/PublicQsoView.vue'), 'utf8')
  assert.match(publicQso, /miniprogramWechatRedirect/, '通联确认页未读取自动跳转开关')
  assert.match(publicQso, /wechat-entry/, '通联确认页未请求小程序直达链接')
  assert.match(publicQso, /留在网页版/, '通联确认页缺少留在网页版入口')
  const publicCard = fs.readFileSync(path.join(root, 'src/views/PublicCardView.vue'), 'utf8')
  assert.match(publicCard, /miniprogramWechatRedirect/, '卡片签收页未读取自动跳转开关')
  assert.match(publicCard, /wechat-entry/, '卡片签收页未请求小程序直达链接')
  assert.match(publicCard, /留在网页版/, '卡片签收页缺少留在网页版入口')
})
