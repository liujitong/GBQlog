<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.admin') }}</h2>
        <p class="page-sub">系统级运营视图：用户与权限、操作审计、DXCC 数据</p>
      </div>
      <div class="toolbar">
        <el-button :icon="Refresh" @click="reloadAll">刷新</el-button>
      </div>
    </div>

    <div class="stat-grid">
      <div class="stat-card">
        <div class="stat-label">注册用户</div>
        <div class="stat-value">{{ stats.users ?? 0 }}</div>
        <div class="stat-hint">活跃 {{ stats.activeUsers ?? 0 }}</div>
      </div>
      <div class="stat-card accent">
        <div class="stat-label">日志簿 / 台站</div>
        <div class="stat-value">{{ stats.logbooks ?? 0 }} / {{ stats.stations ?? 0 }}</div>
        <div class="stat-hint">跨全体用户统计</div>
      </div>
      <div class="stat-card">
        <div class="stat-label">通联总数</div>
        <div class="stat-value">{{ stats.qsoTotal ?? 0 }}</div>
        <div class="stat-hint">全系统 QSO 记录</div>
      </div>
      <div class="stat-card accent">
        <div class="stat-label">已配置呼号</div>
        <div class="stat-value">{{ stats.callsigns ?? 0 }}</div>
        <div class="stat-hint">QSL 卡片 {{ stats.qslCards ?? 0 }} 张</div>
      </div>
    </div>

    <el-tabs v-model="tab" class="admin-tabs">
      <el-tab-pane label="站点设置" name="site">
        <div class="panel panel-pad">
          <el-tabs v-model="siteSubTab" type="border-card" class="site-subtabs">
            <el-tab-pane label="基础信息" name="base">
              <el-form :model="siteForm" label-width="120px" style="max-width: 760px">
                <el-form-item label="站点名称"><el-input v-model="siteForm.name" placeholder="GBQlog" /></el-form-item>
                <el-form-item label="首页标题"><el-input v-model="siteForm.title" /></el-form-item>
                <el-form-item label="首页标语"><el-input v-model="siteForm.subtitle" type="textarea" :rows="2" /></el-form-item>
                <el-form-item label="品牌副标题"><el-input v-model="siteForm.brandSubtitle" placeholder="Amateur Radio Logbook" /></el-form-item>
                <el-form-item label="时区">
                  <el-select v-model="siteForm.timezone" filterable style="width: 260px">
                    <el-option v-for="tz in siteTimezones" :key="tz" :label="tz" :value="tz" />
                  </el-select>
                </el-form-item>
                <el-form-item label="开站时间">
                  <el-date-picker v-model="siteForm.openTime" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"
                                  placeholder="用于首页稳定运行时间" />
                </el-form-item>
                <el-form-item label="备案号"><el-input v-model="siteForm.filingNo" placeholder="如 京ICP备xxxxxx号" /></el-form-item>
              </el-form>
            </el-tab-pane>

            <el-tab-pane label="首页外观" name="appearance">
              <el-form :model="siteForm" label-width="120px" style="max-width: 820px">
                <el-form-item label="站点图标">
                  <div class="asset-row">
                    <el-input v-model="siteForm.icon" placeholder="图片 URL，或点右侧上传" />
                    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*"
                               :on-change="(f) => uploadSiteAsset('icon', f)">
                      <el-button :loading="siteUploading === 'icon'">上传</el-button>
                    </el-upload>
                  </div>
                </el-form-item>
                <el-form-item v-if="siteForm.icon" label="图标预览">
                  <el-image :src="siteForm.icon" fit="contain" style="width: 72px; height: 72px; border-radius: 12px"
                            :preview-src-list="[siteForm.icon]" preview-teleported />
                </el-form-item>
                <el-form-item label="首页背景图">
                  <div class="asset-row">
                    <el-input v-model="siteForm.background" placeholder="图片 URL，或点右侧上传" />
                    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*"
                               :on-change="(f) => uploadSiteAsset('background', f)">
                      <el-button :loading="siteUploading === 'background'">上传</el-button>
                    </el-upload>
                  </div>
                </el-form-item>
                <el-form-item v-if="siteForm.background" label="背景预览">
                  <el-image :src="siteForm.background" fit="cover" style="width: 220px; height: 100px; border-radius: 6px"
                            :preview-src-list="[siteForm.background]" preview-teleported />
                </el-form-item>
                <el-form-item label="横幅背景色">
                  <el-color-picker v-model="siteForm.heroBgColor" clearable />
                  <span class="muted small" style="margin-left: 8px">留空使用默认深蓝渐变</span>
                </el-form-item>
                <el-form-item label="横幅背景图">
                  <div class="asset-row">
                    <el-input v-model="siteForm.heroBgImage" placeholder="图片 URL，或点右侧上传" />
                    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*"
                               :on-change="(f) => uploadSiteAsset('heroBgImage', f)">
                      <el-button :loading="siteUploading === 'heroBgImage'">上传</el-button>
                    </el-upload>
                  </div>
                </el-form-item>
                <el-form-item label="横幅文字颜色"><el-color-picker v-model="siteForm.heroTextColor" clearable /></el-form-item>
                <el-form-item label="日志卡片背景色"><el-color-picker v-model="siteForm.bookBgColor" clearable /></el-form-item>
                <el-form-item label="日志卡片背景图">
                  <div class="asset-row">
                    <el-input v-model="siteForm.bookBgImage" placeholder="图片 URL，或点右侧上传" />
                    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*"
                               :on-change="(f) => uploadSiteAsset('bookBgImage', f)">
                      <el-button :loading="siteUploading === 'bookBgImage'">上传</el-button>
                    </el-upload>
                  </div>
                </el-form-item>
                <el-form-item label="首页指标">
                  <el-checkbox-group v-model="homeStatKeys">
                    <el-checkbox value="uptime">稳定运行时间</el-checkbox>
                    <el-checkbox value="qso">通联记录</el-checkbox>
                    <el-checkbox value="dxcc">DXCC 实体</el-checkbox>
                    <el-checkbox value="grids4">网格统计</el-checkbox>
                    <el-checkbox value="logbooks">公开日志簿</el-checkbox>
                    <el-checkbox value="users">注册用户</el-checkbox>
                  </el-checkbox-group>
                </el-form-item>
              </el-form>
            </el-tab-pane>

            <el-tab-pane label="介绍页" name="intro">
              <el-form :model="siteForm" label-width="120px" style="max-width: 1000px">
                <el-form-item label="首页介绍（HTML）">
                  <div class="intro-editor">
                    <el-input v-model="siteForm.markdown" type="textarea" :rows="14" class="mono"
                              placeholder="直接写 HTML / CSS / JS" />
                    <div v-if="siteForm.markdown" class="intro-preview">
                      <div class="muted hint">预览</div>
                      <IntroFrame :html="siteForm.markdown" />
                    </div>
                  </div>
                </el-form-item>
                <el-form-item label="显示选项">
                  <el-checkbox v-model="siteForm.showPublicLogs">公开日志簿</el-checkbox>
                  <el-checkbox v-model="siteForm.showStats">统计</el-checkbox>
                  <el-checkbox v-model="siteForm.showQrz">QRZ</el-checkbox>
                  <el-checkbox v-model="siteForm.showSpots">Spot</el-checkbox>
                  <el-checkbox v-model="siteForm.showMarkdown">自定义内容</el-checkbox>
                </el-form-item>
                <el-form-item label="QRZ 链接"><el-input v-model="siteForm.qrzUrl" placeholder="https://www.qrz.com/db/N0CALL" /></el-form-item>
                <el-form-item label="Spot 呼号"><el-input v-model="siteForm.spotCallsigns" placeholder="多个用逗号分隔，如 N0CALL" /></el-form-item>
                <el-form-item label="Spot 数据源">
                  <el-checkbox v-model="spotPota">POTA</el-checkbox>
                  <el-checkbox v-model="spotPsk">PSK Reporter</el-checkbox>
                  <el-button size="small" :loading="spotRefreshing" @click="refreshSpots">立即刷新 Spot</el-button>
                </el-form-item>
              </el-form>
            </el-tab-pane>

            <el-tab-pane label="地图底图" name="map">
              <el-form :model="siteForm" label-width="120px" style="max-width: 760px">
                <el-form-item label="底图提供方">
                  <el-select v-model="siteForm.mapProvider" style="width: 280px" @change="onMapProviderChange">
                    <el-option label="高德街道（免 key）" value="gaode" />
                    <el-option label="高德卫星（免 key）" value="gaode-satellite" />
                    <el-option label="腾讯街道（免 key）" value="tencent" />
                    <el-option label="天地图（需 token）" value="tianditu" />
                    <el-option label="不启用底图" value="none" />
                  </el-select>
                </el-form-item>
                <el-form-item label="天地图 Token">
                  <el-input v-model="siteForm.mapTiandituKey" class="mono" placeholder="未配置，点击配置" readonly
                            style="width: 320px" />
                  <el-button style="margin-left: 8px" @click="mapTokenVisible = true">配置 Token</el-button>
                </el-form-item>
              </el-form>
            </el-tab-pane>
          </el-tabs>

          <el-form label-width="0" style="margin-top: 16px">
            <el-form-item>
              <el-button type="primary" :loading="siteSaving" @click="saveSite">保存站点设置</el-button>
            </el-form-item>
          </el-form>
        </div>

        <el-dialog v-model="mapTokenVisible" title="天地图 Token 配置" width="520px" destroy-on-close>
          <el-alert type="info" :closable="false" show-icon
                    title="天地图需要浏览器端 Token；请到天地图控制台申请后填入。" style="margin-bottom: 12px" />
          <el-input v-model="siteForm.mapTiandituKey" class="mono" placeholder="天地图 tk" />
          <template #footer>
            <el-button @click="mapTokenVisible = false">取消</el-button>
            <el-button type="primary" :loading="siteSaving" @click="saveMapToken">保存并关闭</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <el-tab-pane label="微信小程序" name="miniprogram">
        <div class="panel panel-pad">
          <div class="mp-status-row">
            <el-tag :type="mpConfig.available ? 'success' : (mpConfig.configured ? 'warning' : 'info')"
                    size="small" effect="plain">{{ mpStatusText }}</el-tag>
            <span class="muted small">{{ mpSourceText }}</span>
          </div>
          <el-form :model="mpForm" label-width="170px" style="max-width: 640px" @submit.prevent>
            <el-form-item label="启用小程序">
              <el-switch v-model="mpForm.enabled" />
            </el-form-item>
            <el-form-item label="微信内自动打开小程序">
              <el-switch v-model="mpForm.wechatRedirect" />
            </el-form-item>
            <el-form-item label="AppID">
              <el-input v-model="mpForm.appId" class="mono" placeholder="wx 开头的 18 位 AppID；留空使用环境变量" />
            </el-form-item>
            <el-form-item label="AppSecret">
              <el-input v-model="mpForm.appSecret" class="mono" type="password" show-password
                        :placeholder="mpConfig.hasAppSecret ? '已配置，留空保持不变' : '小程序 AppSecret'" />
            </el-form-item>
            <el-form-item v-if="mpConfig.appSecretFromDb" label=" ">
              <el-checkbox v-model="mpForm.clearSecret">清除已保存的 AppSecret</el-checkbox>
            </el-form-item>
            <el-form-item label="小程序码尺寸">
              <el-input-number v-model="mpForm.width" :min="280" :max="1280" :step="10" controls-position="right" />
            </el-form-item>
            <el-form-item label="生码环境">
              <el-radio-group v-model="mpForm.envVersion">
                <el-radio-button v-for="opt in mpEnvOptions" :key="opt.value" :value="opt.value">
                  {{ opt.label }}
                </el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="生码落地页">
              <el-input v-model="mpForm.page" class="mono" placeholder="pages/gateway/gateway" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="mpSaving" @click="saveMiniProgram">保存配置</el-button>
              <el-button :loading="mpTesting" @click="testMiniProgram">测试生码</el-button>
            </el-form-item>
          </el-form>
          <div v-if="mpTestImage" class="mp-test-preview">
            <img :src="mpTestImage" alt="测试小程序码" />
            <span class="muted small">测试码仅验证生码配置，不对应具体通联</span>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="数据更新" name="refdata">
        <div class="panel panel-pad">
          <h3 class="section-title">DXCC 实体</h3>
          <el-descriptions :column="2" border size="small" style="margin-bottom: 10px">
            <el-descriptions-item label="前缀条目">{{ dxcc.prefixCount ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="实体数">{{ dxcc.entityCount ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="最后检查">{{ utcToLocal(dxcc.lastCheckedAt) || '—' }}</el-descriptions-item>
            <el-descriptions-item label="最后更新">{{ utcToLocal(dxcc.lastUpdateAt) || '—' }}</el-descriptions-item>
            <el-descriptions-item label="状态" :span="2">{{ dxcc.status || '—' }} {{ dxcc.message || '' }}</el-descriptions-item>
          </el-descriptions>
          <el-button type="primary" :loading="dxccChecking" @click="checkDxcc(true)">更新 DXCC</el-button>

          <h3 class="section-title" style="margin-top: 24px">业余卫星</h3>
          <el-descriptions :column="3" border size="small" style="margin-bottom: 10px">
            <el-descriptions-item label="卫星数">{{ refdata.satellites?.count ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="最后更新">{{ utcToLocal(refdata.satellites?.lastUpdated) || '—' }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ refdata.satellites?.lastStatus || '—' }}</el-descriptions-item>
          </el-descriptions>
          <el-button type="primary" :loading="satRefreshing" @click="refreshSatellites">更新业余卫星</el-button>
          <p class="muted small">来源：CelesTrak amateur 分组，含卫星名称与 NORAD 编号。</p>

          <h3 class="section-title" style="margin-top: 24px">POTA 公园</h3>
          <el-descriptions :column="3" border size="small" style="margin-bottom: 10px">
            <el-descriptions-item label="公园数">{{ refdata.pota?.count ?? '—' }}</el-descriptions-item>
            <el-descriptions-item label="最后更新">{{ utcToLocal(refdata.pota?.lastUpdated) || '—' }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ refdata.pota?.lastStatus || '—' }}</el-descriptions-item>
          </el-descriptions>
          <el-button type="primary" :loading="potaRefreshing" @click="refreshPota">更新 POTA</el-button>
          <p class="muted small">来源：pota.app 全量公园列表。</p>
        </div>
      </el-tab-pane>
      <el-tab-pane label="系统更新" name="update">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 14px">
            <el-button type="primary" :loading="updateLoading" :icon="Refresh" @click="checkUpdate">
              检查更新
            </el-button>
            <el-switch v-model="autoUpdateEnabled" active-text="自动更新"
                       @change="saveAutoUpdate" style="margin-left: 14px" />
            <el-select v-model="updateSource" style="width: 150px; margin-left: 10px" title="更新源">
              <el-option label="自动（较新）" value="auto" />
              <el-option label="GitHub" value="github" />
              <el-option label="Gitee" value="gitee" />
            </el-select>
            <el-button type="warning" :loading="updateApplying || updateRunning"
                       @click="applyUpdate">立即更新</el-button>
            <el-link v-if="updateInfo?.url" :href="updateInfo.url" target="_blank" type="primary">
              打开发布页
            </el-link>
          </div>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="当前版本">{{ updateInfo?.current || '—' }}</el-descriptions-item>
            <el-descriptions-item label="最新版本">
              {{ updateInfo?.latest || '—' }}
              <el-tag v-if="updateInfo?.updateAvailable" type="warning" size="small" style="margin-left: 8px">
                有新版本
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="来源">{{ updateInfo?.source || '—' }}</el-descriptions-item>
            <el-descriptions-item label="发布时间">{{ updateInfo?.publishedAt || '—' }}</el-descriptions-item>
          </el-descriptions>
          <div v-if="updateInfo?.sources?.length" style="margin-top: 10px">
            <span class="muted" style="margin-right: 8px">检查结果：</span>
            <el-tag v-for="s in updateInfo.sources" :key="s.source" size="small" effect="plain"
                    style="margin-right: 8px">
              {{ s.source === 'github' ? 'GitHub' : 'Gitee' }} · {{ s.latest }}
            </el-tag>
            <el-link v-for="s in updateInfo.sources" :key="s.source + '-link'"
                     :href="s.url" target="_blank" type="primary" style="margin-right: 10px">
              {{ s.source === 'github' ? 'GitHub 发布页' : 'Gitee 发布页' }}
            </el-link>
          </div>
          <p v-if="updateInfo?.message" class="muted" style="margin-top: 12px">{{ updateInfo.message }}</p>
          <p v-if="updateInfo?.updateAvailable" class="muted" style="margin-top: 12px">
            软件内置自动更新：开启后后端会定期检查 GitHub / Gitee，取较新版本下载并自动替换前后端；
            也可以点上方「立即更新」。更新时服务会短暂重启，完成后刷新页面即可。
          </p>
          <pre v-if="updateInfo?.notes" class="muted update-notes">{{ updateInfo.notes }}</pre>
        </div>
      </el-tab-pane>
      <el-tab-pane label="运行状态" name="runtime">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 10px">
            <el-button :icon="Refresh" :loading="runtimeLoading" @click="loadRuntime">刷新运行状态</el-button>
            <span class="muted">只展示文本，不做可视化</span>
          </div>
          <pre class="runtime-pre">{{ runtimeText || '加载中…' }}</pre>
        </div>
      </el-tab-pane>
      <el-tab-pane label="用户管理" name="users">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <el-input v-model="userKeyword" placeholder="搜索用户名 / 昵称 / 邮箱" clearable
                      style="width: 260px" @keyup.enter="searchUsers" />
            <el-button :icon="Search" @click="searchUsers">搜索</el-button>
          </div>
          <el-table :data="users" v-loading="loadingUsers" style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column label="用户" min-width="180">
              <template #default="{ row }">
                <div class="user-cell">
                  <strong>{{ row.nickname || row.username }}</strong>
                  <span class="muted mono">{{ row.username }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="email" label="邮箱" min-width="180" show-overflow-tooltip />
            <el-table-column label="角色" width="150">
              <template #default="{ row }">
                <el-select :model-value="row.role" size="small" style="width: 128px"
                           @change="(v) => changeUser(row, { role: v })">
                  <el-option label="管理员" value="SYSTEM_ADMIN" />
                  <el-option label="操作员" value="OPERATOR" />
                  <el-option label="访客" value="VISITOR" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="130">
              <template #default="{ row }">
                <el-select :model-value="row.status" size="small" style="width: 108px"
                           @change="(v) => changeUser(row, { status: v })">
                  <el-option label="正常" value="ACTIVE" />
                  <el-option label="禁用" value="DISABLED" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="最近登录" width="160">
              <template #default="{ row }">
                <span class="muted">{{ row.lastLoginAt ? utcToLocal(row.lastLoginAt) : '从未登录' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="注册时间" width="160">
              <template #default="{ row }"><span class="muted">{{ utcToLocal(row.createdAt) }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="200" fixed="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="resetPassword(row)">重置密码</el-button>
                <el-button text type="danger" size="small" @click="removeUser(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination v-model:current-page="userPage" v-model:page-size="userSize" :total="userTotal"
                           layout="total, prev, pager, next" @current-change="loadUsers" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="呼号管理" name="callsigns">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <el-input v-model="adminCallsignInput" class="mono" placeholder="输入执照呼号，如 N0CALL"
                      style="width: 240px" @keyup.enter="addAdminCallsign" />
            <el-button type="primary" :loading="adminCallsignSaving" @click="addAdminCallsign">添加呼号</el-button>
            <el-button :icon="Refresh" @click="loadAdminCallsigns">刷新</el-button>
            <span class="muted">呼号绑定/解绑/转移归属仅系统管理员；QSL 地址在「台站与资源 → 呼号」维护。</span>
          </div>
          <el-table :data="adminCallsigns" v-loading="adminCallsignLoading" style="width: 100%">
            <el-table-column prop="callsign" label="呼号" width="150">
              <template #default="{ row }"><span class="mono strong">{{ row.callsign }}</span></template>
            </el-table-column>
            <el-table-column prop="userId" label="归属用户 ID" width="130" />
            <el-table-column label="QSL 通信地址" min-width="220" show-overflow-tooltip>
              <template #default="{ row }">{{ row.qslAddress || '未配置' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="190" align="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="openAdminTransfer(row)">转移归属</el-button>
                <el-button text type="danger" size="small" @click="removeAdminCallsign(row)">解绑</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <el-dialog v-model="adminTransferVisible" title="转移呼号归属" width="460px" destroy-on-close>
          <el-form label-width="90px">
            <el-form-item label="呼号"><span class="mono strong">{{ adminTransferTarget?.callsign }}</span></el-form-item>
            <el-form-item label="目标账号">
              <el-select v-model="adminTransferUserId" filterable remote clearable reserve-keyword
                         :remote-method="searchAdminTransferUsers" :loading="adminTransferSearching"
                         placeholder="输入用户名/昵称搜索" style="width: 100%">
                <el-option v-for="u in adminTransferCandidates" :key="u.id" :value="u.id"
                           :label="`${u.nickname || u.username} (${u.username})`" />
              </el-select>
            </el-form-item>
          </el-form>
          <el-alert type="warning" :closable="false" show-icon
                    title="转移后呼号、台站归属和日志簿成员会一起迁移，原归属账号保留操作员权限。" />
          <template #footer>
            <el-button @click="adminTransferVisible = false">取消</el-button>
            <el-button type="primary" :loading="adminTransferSaving" @click="doAdminTransfer">确认转移</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <el-tab-pane label="操作审计" name="audit">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <el-select v-model="auditAction" placeholder="动作筛选" clearable filterable allow-create
                       style="width: 220px" @change="searchAudit">
              <el-option v-for="a in actions" :key="a" :label="a" :value="a" />
            </el-select>
            <el-button :icon="Search" @click="searchAudit">查询</el-button>
            <el-select v-model="auditClient" placeholder="使用端" clearable style="width: 132px" @change="searchAudit">
              <el-option v-for="c in auditClientOptions" :key="c.value" :label="c.label" :value="c.value" />
            </el-select>
            <el-input-number v-model="auditExportLimit" :min="1" :max="5000" size="small"
                             controls-position="right" style="width: 110px" />
            <span class="muted">条</span>
            <el-input-number v-model="auditExportDays" :min="0" :max="3650" size="small"
                             controls-position="right" style="width: 100px" />
            <span class="muted">天内（0=不限）</span>
            <el-button @click="downloadAudit('txt')">导出 TXT</el-button>
            <el-button @click="downloadAudit('json')">导出 JSON</el-button>
          </div>
          <el-table :data="audits" v-loading="loadingAudit" size="small" style="width: 100%">
            <el-table-column label="时间" width="160">
              <template #default="{ row }"><span class="muted">{{ utcToLocal(row.createdAt) }}</span></template>
            </el-table-column>
            <el-table-column label="操作人" width="140">
              <template #default="{ row }">
                <div v-if="row.actorType === 'EXTERNAL'" class="audit-actor">
                  <el-tag size="small" type="warning" effect="dark" class="mono">OUT</el-tag>
                  <span v-if="row.actorAccount" class="audit-account muted">{{ row.actorAccount }}</span>
                </div>
                <el-tag v-else-if="row.actorType === 'SYSTEM'" size="small" type="info" effect="plain">System</el-tag>
                <el-tag v-else-if="row.actorType === 'PUBLIC'" size="small" type="success" effect="plain">公开页</el-tag>
                <span v-else>{{ row.username || row.actorAccount || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="使用端" width="132">
              <template #default="{ row }">
                <div class="audit-client">
                  <el-tag size="small" :type="auditClientTagType(row.clientType)" effect="plain">
                    {{ auditClientLabel(row.clientType) }}
                  </el-tag>
                  <span v-if="row.clientVersion" class="audit-version muted mono">v{{ row.clientVersion }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="action" label="动作" width="150">
              <template #default="{ row }">
                <el-tag size="small" effect="plain">{{ row.action }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="对象" width="180">
              <template #default="{ row }">
                <span class="mono muted">{{ row.entity }}{{ row.entityId ? `#${row.entityId}` : '' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="detail" label="详情" min-width="240" show-overflow-tooltip />
            <el-table-column prop="ip" label="IP / 来源" width="240">
              <template #default="{ row }">
                <el-tooltip :content="auditIpFull(row)" placement="top" :show-after="150">
                  <span class="ip-cell" :title="auditIpFull(row)">
                    <span class="mono muted">{{ row.ip || '—' }}</span>
                    <span v-if="row.ipLocation" class="ip-location">（{{ row.ipLocation }}）</span>
                  </span>
                </el-tooltip>
              </template>
            </el-table-column>
          </el-table>
          <div class="pager">
            <el-pagination v-model:current-page="auditPage" v-model:page-size="auditSize" :total="auditTotal"
                           layout="total, prev, pager, next" @current-change="loadAudit" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="数据迁移" name="migrate">
        <div class="panel panel-pad">
          <h4 class="migrate-title">完整迁移包（配置 + 数据）</h4>
          <p class="muted hint">
            一个文件同时导出/导入全部配置和业务数据：站点设置、SMTP、邮件模板、地图、
            QSL 图片库、用户偏好、账号、呼号、日志簿、台站、设备、QSO、卡片和审计记录。
            适合同版本系统整体迁移或灾备。
          </p>
          <div class="toolbar" style="margin-bottom: 10px">
            <el-button type="primary" :loading="migrationExporting" @click="exportMigration">
              导出完整迁移包
            </el-button>
            <el-upload :auto-upload="false" :limit="1" accept=".json"
                       :on-change="(f) => (migrationFile = f.raw)" :on-remove="() => (migrationFile = null)">
              <el-button :loading="migrationImporting">选择迁移包</el-button>
            </el-upload>
            <el-button type="warning" :loading="migrationImporting" :disabled="!migrationFile"
                       @click="importMigration">导入完整迁移包</el-button>
            <span class="muted">{{ migrationFile ? migrationFile.name : '未选择文件' }}</span>
          </div>
          <el-alert type="warning" :closable="false" show-icon
                    title="导入会覆盖当前全部数据和配置。请先导出当前迁移包作为备份，再执行导入。" />
          <el-alert v-if="migrationResult" :title="migrationResult" type="success" :closable="false" show-icon
                    style="margin-top: 12px" />
          <pre v-if="migrationCounts" class="migration-counts">{{ migrationCounts }}</pre>
        </div>
      </el-tab-pane>


      <el-tab-pane label="SMTP 邮件" name="mail">
        <div class="panel panel-pad">
          <p class="muted hint">
            邮件用于公开页的「索取通信地址」与「发送确认 / 签收链接」。留空时使用部署时的默认配置。
          </p>

          <el-descriptions :column="1" border size="small" style="margin-bottom: 14px">
            <el-descriptions-item label="当前状态">
              <el-tag :type="mail.source === 'NONE' ? 'info' : 'success'" size="small" effect="plain">
                {{ mail.source === 'DB' ? '使用系统管理配置' : mail.source === 'ENV' ? '使用环境变量' : '未配置' }}
              </el-tag>
            </el-descriptions-item>
          </el-descriptions>

          <el-form label-width="110px" style="max-width: 560px" @submit.prevent>
            <el-form-item label="SMTP 服务器">
              <el-input v-model="mailForm.host" class="mono" placeholder="如 smtp.qq.com；留空回落到环境变量" />
            </el-form-item>
            <el-form-item label="端口">
              <el-input v-model="mailForm.port" class="mono" placeholder="465（SSL）或 587（STARTTLS）" />
            </el-form-item>
            <el-form-item label="账号">
              <el-input v-model="mailForm.username" class="mono" placeholder="发信邮箱账号；留空表示无需认证" />
            </el-form-item>
            <el-form-item label="密码 / 授权码">
              <el-input v-model="mailForm.password" class="mono" type="password" show-password
                        :placeholder="mail.passwordSet ? '已设置，留空保持不变' : 'SMTP 授权码'" />
            </el-form-item>
            <el-form-item label="发件人">
              <el-input v-model="mailForm.from" class="mono" placeholder="如 GBQlog <user@example.com>（可选）" />
            </el-form-item>
            <el-form-item label="SSL (465)">
              <el-switch v-model="mailForm.ssl" />
              <span class="muted" style="margin-left: 10px; font-size: 12px">
                465 端口开；587 端口请关闭（自动使用 STARTTLS）
              </span>
            </el-form-item>
            <el-form-item label="测试收件人">
              <el-input v-model="mailForm.testTo" class="mono" placeholder="填你自己的邮箱，保存后发一封测试邮件" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="mailSaving" @click="saveMail">保存配置</el-button>
              <el-button :loading="mailTesting" @click="testMail">发送测试邮件</el-button>
            </el-form-item>
          </el-form>
        </div>

        </el-tab-pane>
      <el-tab-pane label="邮件模板" name="mailTemplates">
<div class="panel panel-pad" style="margin-top: 16px">
          <h3 class="section-title">邮件模板</h3>
          <p class="muted hint">
            正文按 HTML 发送，可以写内联 CSS 或 <code>&lt;style&gt;</code>。占位符写成
            <code v-pre>{{key}}</code>，点击下面的按钮插入到光标处；未识别的占位符发送时会被清空。
          </p>

          <div class="mail-editor-grid">
          <el-form label-width="110px" style="max-width: 920px">
            <el-form-item label="模板">
              <el-select v-model="templateType" style="width: 280px" @change="applyTemplate">
                <el-option v-for="t in mailTemplates" :key="t.type" :label="t.label" :value="t.type" />
              </el-select>
            </el-form-item>
            <el-form-item label="语言">
              <el-radio-group v-model="templateLang" @change="applyTemplate">
                <el-radio-button label="zh">中文</el-radio-button>
                <el-radio-button label="en">English</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="邮件主题">
              <el-input v-model="templateForm.subject" class="mono" />
            </el-form-item>
            <el-form-item label="可用占位符">
              <div class="placeholder-list">
                <el-button v-for="ph in mailPlaceholders" :key="ph.key" size="small" plain
                           :title="ph.label" @click="insertPlaceholder(ph.key)">
                  {{ ph.label }}
                  <span class="mono placeholder-key">{{ placeholderToken(ph.key) }}</span>
                </el-button>
              </div>
            </el-form-item>
            <el-form-item label="正文 HTML / CSS">
              <el-input ref="templateBodyRef" v-model="templateForm.body" type="textarea"
                        :rows="20" class="mono" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="templateSaving" @click="saveTemplate">保存模板</el-button>
              <el-button :loading="templateSaving" @click="resetTemplate">恢复默认</el-button>
              <el-button @click="formatTemplateBody">格式化 HTML</el-button>
              <el-button :loading="templatePreviewing" @click="loadTemplatePreview">预览</el-button>
              <span class="muted small" style="margin-left: 10px">保存后立即生效，无需重启。</span>
            </el-form-item>
          </el-form>
          <div class="template-preview">
            <div class="template-preview-head">
              <b>邮件预览</b>
              <span class="muted" v-if="templatePreview.qsoCallsign">随机 QSO：{{ templatePreview.qsoCallsign }}</span>
            </div>
            <div class="template-preview-subject">{{ templatePreview.subject || '主题预览' }}</div>
            <div class="template-preview-body" v-html="templatePreview.body || '<p class=\'muted\'>点击“预览”查看渲染结果</p>'"></div>
          </div>
          </div>
        </div>
            </el-tab-pane>

    </el-tabs>

    <el-dialog v-model="updateDialog" title="系统更新" width="min(560px, 92vw)" :close-on-click-modal="false"
               :show-close="!updateRunning && !updateRestarting" class="update-dialog">
      <div class="update-progress-head">
        <div class="update-progress-title">
          <div class="update-version">v{{ updateInfo?.current || '—' }} → v{{ updateTargetVersion || updateInfo?.latest || '—' }}</div>
          <div class="update-operation">{{ updatePhase || '准备更新' }}</div>
        </div>
        <div class="update-percent">{{ updatePercent }}<span>%</span></div>
      </div>
      <el-progress :percentage="updatePercent" :stroke-width="10" :show-text="false"
                   :status="updateError ? 'exception' : (updatePercent >= 100 ? 'success' : undefined)" />
      <div v-if="updateTotalBytes > 0" class="update-transfer">
        <span class="mono update-transfer-name">{{ updateAssetName || '更新文件' }}</span>
        <span>{{ formatBytes(updateDownloadedBytes) }} / {{ formatBytes(updateTotalBytes) }}</span>
        <span v-if="updateSpeedBps > 0">速度 {{ formatSpeed(updateSpeedBps) }}</span>
        <span v-if="updateEtaSeconds >= 0">剩余 {{ formatEta(updateEtaSeconds) }}</span>
      </div>
      <div v-else-if="updateAssetName" class="update-transfer">
        <span class="mono update-transfer-name">{{ updateAssetName }}</span>
      </div>
      <div class="update-steps">
        <div v-for="(s, idx) in updateSteps" :key="s.key" class="update-step" :class="updateStepClass(idx)">
          <span class="update-step-dot">{{ updateStepClass(idx) === 'done' ? '✓' : idx + 1 }}</span>
          <span>{{ s.label }}</span>
        </div>
      </div>
      <div v-if="updateRestarting" class="update-restart-hint">
        <span class="update-spinner"></span>
        <span>服务正在重启，已等待 {{ updateRestartSeconds }} 秒…</span>
      </div>
      <div v-if="updateError" class="update-error">{{ updateError }}</div>
      <pre v-if="updateLogs.length" class="update-terminal">{{ updateLogs.join('\n') }}</pre>
      <template #footer>
        <el-button :disabled="updateRunning || updateRestarting" @click="updateDialog = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import IntroFrame from '@/components/IntroFrame.vue'
import { html_beautify } from 'js-beautify'
import api, { downloadFile } from '@/api'
import { utcToLocal } from '@/utils/format'

const { t } = useI18n()

const siteTimezones = ['Asia/Shanghai','Asia/Taipei','Asia/Hong_Kong','Asia/Tokyo','Asia/Seoul','UTC','Europe/London','Europe/Berlin','America/New_York','America/Los_Angeles']
const siteSubTab = ref('base')
const mapTokenVisible = ref(false)
const siteForm = ref({ name:'GBQlog', title:'业余无线电通联日志', subtitle:'', icon:'', brandSubtitle:'Amateur Radio Logbook', timezone:'Asia/Shanghai', mapProvider:'gaode', mapTiandituKey:'', background:'', heroBgColor:'', heroBgImage:'', heroTextColor:'', bookBgColor:'', bookBgImage:'', markdown:'', qrzUrl:'', spotCallsigns:'', openTime:'', filingNo:'', homeStats:'uptime,qso,dxcc,grids4', showPublicLogs:true, showStats:true, showQrz:true, showSpots:true, showMarkdown:true })
const homeStatKeys = ref(['uptime','qso','dxcc','grids4'])
const siteSaving = ref(false)
const siteUploading = ref('')
const spotPota = ref(true)
const spotPsk = ref(true)
const spotRefreshing = ref(false)

async function refreshSpots() {
  spotRefreshing.value = true
  try {
    const r = await api.post('/admin/spots/refresh')
    ElMessage.success(`Spot 已刷新：POTA ${r.pota || 0}，PSK ${r.pskreporter || 0}`)
  } finally {
    spotRefreshing.value = false
  }
}

async function uploadSiteAsset(field, file) {
  const raw = file?.raw || file
  if (!raw) return
  siteUploading.value = field
  try {
    const fd = new FormData()
    fd.append('file', raw)
    const url = await api.post('/qsl-images/upload', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
    siteForm.value[field] = typeof url === 'string' ? url : (url?.url || '')
    await saveSite()
    ElMessage.success('图片已上传并保存')
  } catch (e) {
    ElMessage.error(e?.message || '上传失败')
  } finally {
    siteUploading.value = ''
  }
}

async function loadSite() {
  siteForm.value = { ...siteForm.value, ...(await api.get('/admin/site-settings').catch(() => ({}))) }
  autoUpdateEnabled.value = String(siteForm.value.autoUpdate ?? 'true') !== 'false'
  homeStatKeys.value = String(siteForm.value.homeStats || 'uptime,qso,dxcc,grids4').split(',')
    .map(s => s.trim()).filter(Boolean).map(k => k === 'vucc' ? 'grids4' : k)
  const src = String(siteForm.value.spotSources || 'pota,pskreporter').toLowerCase()
  spotPota.value = src.includes('pota')
  spotPsk.value = src.includes('pskreporter')
}

function onMapProviderChange(v) {
  if (v === 'tianditu') mapTokenVisible.value = true
}

async function saveMapToken() {
  await saveSite()
  mapTokenVisible.value = false
}

async function saveSite() {
  siteSaving.value = true
  try {
    siteForm.value.spotSources = [spotPota.value ? 'pota' : '', spotPsk.value ? 'pskreporter' : ''].filter(Boolean).join(',')
    siteForm.value.homeStats = homeStatKeys.value.join(',')
    await api.put('/admin/site-settings', siteForm.value)
    ElMessage.success('站点设置已保存')
  } finally {
    siteSaving.value = false
  }
}

const updateInfo = ref(null)
const autoUpdateEnabled = ref(true)
const updateApplying = ref(false)
const updateRunning = ref(false)
const updateDialog = ref(false)
const updatePercent = ref(0)
const updatePhase = ref('')
const updateLogs = ref([])
const updateError = ref('')
const updateRestartSeconds = ref(0)
const updateStage = ref('idle')
const updateTargetVersion = ref('')
const updateAssetName = ref('')
const updateDownloadedBytes = ref(0)
const updateTotalBytes = ref(0)
const updateSpeedBps = ref(0)
const updateEtaSeconds = ref(-1)
let restartTimer = null
const updateRestarting = ref(false)
let updateTimer = null
const updateLoading = ref(false)
const updateSource = ref('auto')

const updateSteps = [
  { key: 'prepare', label: '准备更新' },
  { key: 'download_jar', label: '下载后端 JAR' },
  { key: 'download_dist', label: '下载前端资源' },
  { key: 'extract_web', label: '解压前端资源' },
  { key: 'replace_web', label: '替换前端文件' },
  { key: 'backup_jar', label: '备份后端 JAR' },
  { key: 'write_jar', label: '替换后端 JAR' },
  { key: 'done', label: '等待服务重启' },
]
const updateStepOrder = updateSteps.map(s => s.key)
const updateStepIndex = computed(() => {
  const idx = updateStepOrder.indexOf(updateStage.value)
  if (idx >= 0) return idx
  return updateRestarting.value ? updateStepOrder.length - 1 : 0
})
function updateStepClass(idx) {
  if (updateStage.value === 'error') return ''
  if (updateRestarting.value) return 'done'
  if (idx < updateStepIndex.value) return 'done'
  if (idx === updateStepIndex.value) return updateStage.value === 'done' ? 'done' : 'active'
  return ''
}
function resetUpdateProgress() {
  updatePercent.value = 0
  updatePhase.value = '准备更新'
  updateLogs.value = []
  updateError.value = ''
  updateStage.value = 'prepare'
  updateAssetName.value = ''
  updateDownloadedBytes.value = 0
  updateTotalBytes.value = 0
  updateSpeedBps.value = 0
  updateEtaSeconds.value = -1
  updateRestartSeconds.value = 0
  updateRestarting.value = false
  updateTargetVersion.value = updateInfo.value?.latest || ''
}
function formatBytes(bytes) {
  const n = Number(bytes) || 0
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(1)} MB`
  return `${(n / 1024 / 1024 / 1024).toFixed(2)} GB`
}
function formatSpeed(bps) {
  const n = Number(bps) || 0
  return n > 0 ? `${formatBytes(n)}/s` : '—'
}
function formatEta(sec) {
  const n = Number(sec)
  if (!Number.isFinite(n) || n < 0) return '—'
  if (n < 60) return `${Math.round(n)} 秒`
  const m = Math.floor(n / 60)
  const s = Math.round(n % 60)
  return `${m} 分 ${s} 秒`
}
const runtimeText = ref('')
const runtimeLoading = ref(false)

async function loadRuntime() {
  runtimeLoading.value = true
  try {
    const r = await api.get('/admin/runtime')
    const uptime = Number(r.uptimeSeconds || 0)
    const days = Math.floor(uptime / 86400)
    const hours = Math.floor((uptime % 86400) / 3600)
    const minutes = Math.floor((uptime % 3600) / 60)
    runtimeText.value = [
      `版本：${r.version}`,
      `运行时长：${days} 天 ${hours} 小时 ${minutes} 分`,
      `启动时间：${r.startedAt}`,
      `Java：${r.javaVersion}`,
      `操作系统：${r.os}`,
      `CPU：${r.processors} 核`,
      `堆内存：${r.heapUsedMb} / ${r.heapMaxMb} MB`,
      `线程数：${r.threads}`,
      `时区：${r.timezone}`,
      `服务器 UTC 时间：${r.serverTimeUtc}`
    ].join('\n')
  } finally {
    runtimeLoading.value = false
  }
}

async function checkUpdate() {
  updateLoading.value = true
  try {
    updateInfo.value = await api.get('/meta/update', { params: { force: true } })
  } finally {
    updateLoading.value = false
  }
}

async function saveAutoUpdate() {
  await api.put('/admin/site-settings', { autoUpdate: autoUpdateEnabled.value })
  ElMessage.success(autoUpdateEnabled.value ? '已开启自动更新' : '已关闭自动更新')
}

async function applyUpdate() {
  if (updateRunning.value) return
  updateApplying.value = true
  updateError.value = ''
  try {
    const params = updateSource.value === 'auto' ? undefined : { source: updateSource.value }
    const r = await api.post('/admin/update/apply', null, { silent: true, params })
    if (!r.started) {
      if (r.running) {
        updateDialog.value = true
        pollUpdate()
      } else {
        ElMessage.info(r.message || '当前已是最新版本')
      }
      return
    }
    updateDialog.value = true
    resetUpdateProgress()
    updateTargetVersion.value = r.latest || updateInfo.value?.latest || ''
    updateRunning.value = true
    pollUpdate()
  } catch (e) {
    const status = e?.response?.status || 0
    if (!status || status >= 500) {
      // 更新过程中后端会重启，网关短暂 502/503 是正常现象，不要弹红色报错吓人
      updateDialog.value = true
      resetUpdateProgress()
      updateRunning.value = true
      updateRestarting.value = true
      updateStage.value = 'done'
      updateLogs.value = ['更新请求已发出，服务正在重启…', '通常需要 20–60 秒，请不要重复点击。']
      updatePhase.value = '等待服务重启'
      setTimeout(() => watchRestart(), 3000)
      ElMessage.info('更新已开始，服务正在重启，请稍候')
    } else {
      ElMessage.error(e.message || '更新启动失败')
    }
  } finally {
    updateApplying.value = false
  }
}

function beginRestartWait() {
  if (updateTimer) {
    clearInterval(updateTimer)
    updateTimer = null
  }
  updateRestarting.value = true
  updateRunning.value = false
  updateStage.value = 'done'
  if (!updatePhase.value || updatePhase.value === 'idle') {
    updatePhase.value = '服务正在重启'
  }
  updateRestartSeconds.value = 0
  if (!restartTimer) watchRestart()
}

function watchRestart() {
  if (restartTimer) clearInterval(restartTimer)
  updateRestartSeconds.value = 0
  restartTimer = setInterval(async () => {
    updateRestartSeconds.value += 2
    try {
      const cfg = await api.get('/meta/config', { silent: true })
      if (cfg?.version) {
        const current = updateInfo.value?.current
        if (!current || cfg.version !== current) {
          clearInterval(restartTimer)
          restartTimer = null
          updatePercent.value = 100
          updateDownloadedBytes.value = updateTotalBytes.value
          updateSpeedBps.value = 0
          updateEtaSeconds.value = 0
          updateAssetName.value = ''
          updateRestarting.value = false
          updateRunning.value = false
          ElMessage.success('服务已更新，正在刷新页面')
          setTimeout(() => window.location.reload(), 800)
          return
        }
        // 服务恢复了但还是旧版本：可能是更新失败，也可能是旧进程还没退出，先多等一会儿
        if (updateRestartSeconds.value >= 10) {
          clearInterval(restartTimer)
          restartTimer = null
          updateRestarting.value = false
          updateRunning.value = false
          updatePhase.value = '服务已恢复，但版本未变化'
          updateLogs.value = [...updateLogs.value, '版本未变化，请刷新页面后重新点击更新。']
          ElMessage.warning('服务已恢复，但版本未变化，请刷新后重试')
          return
        }
      }
    } catch (e) {
      // 还在重启，继续等
    }
    if (updateRestartSeconds.value >= 90) {
      clearInterval(restartTimer)
      restartTimer = null
      updatePhase.value = '服务重启时间较长'
      updateLogs.value = [...updateLogs.value, '已等待 90 秒，仍未恢复；请刷新页面或稍后重试。']
    }
  }, 2000)
}

function pollUpdate() {
  if (updateTimer) clearInterval(updateTimer)
  updateTimer = setInterval(async () => {
    try {
      const p = await api.get('/admin/update/progress', { silent: true })
      updatePercent.value = Number(p.percent || 0)
      updateStage.value = p.stage || ''
      updatePhase.value = p.phase || ''
      updateLogs.value = p.logs || []
      updateRunning.value = !!p.running
      updateError.value = p.error || ''
      updateAssetName.value = p.assetName || ''
      updateDownloadedBytes.value = Number(p.downloadedBytes || 0)
      updateTotalBytes.value = Number(p.totalBytes || 0)
      updateSpeedBps.value = Number(p.speedBps || 0)
      updateEtaSeconds.value = p.etaSeconds == null ? -1 : Number(p.etaSeconds)
      // 新进程的进度状态是 idle/0%；如果界面已经在等重启，直接转入恢复探测
      if (!p.running && !p.error && updateRestarting.value && p.percent === 0) {
        beginRestartWait()
        return
      }
      if (!p.running && p.error) {
        clearInterval(updateTimer)
        updateTimer = null
      }
      if (!p.running && !p.error && p.percent >= 100) {
        updateStage.value = 'done'
        updatePhase.value = '更新完成，等待服务重启'
        updateSpeedBps.value = 0
        beginRestartWait()
      }
    } catch (e) {
      // 后端重启时请求会失败：停止轮询，改由 watchRestart 探测服务恢复后刷新
      if (updateRunning.value || updateRestarting.value) {
        beginRestartWait()
      }
    }
  }, 500)
}

// ---- 数据迁移 ----
const newSqlFile = ref(null)
const legacyFile = ref(null)
const legacyCallsign = ref('')
const legacySuffix = ref('')
const migrating = ref(false)
const migrateResult = ref('')
const configFile = ref(null)
const configImporting = ref(false)
const configResult = ref('')
const migrationFile = ref(null)
const migrationExporting = ref(false)
const migrationImporting = ref(false)
const migrationResult = ref('')
const migrationCounts = ref('')

async function exportMigration() {
  migrationExporting.value = true
  try {
    await downloadFile('/admin/migration/export',
      `gbqlog-migration-${new Date().toISOString().slice(0, 10)}.json`)
    ElMessage.success('完整迁移包已导出')
  } finally {
    migrationExporting.value = false
  }
}

async function importMigration() {
  if (!migrationFile.value) return
  try {
    await ElMessageBox.confirm(
      '导入将覆盖当前全部配置和业务数据，且不可撤销。确认已导出当前迁移包作为备份？',
      '导入完整迁移包', { type: 'warning', confirmButtonText: '确认导入' })
  } catch {
    return
  }
  migrationImporting.value = true
  migrationResult.value = ''
  migrationCounts.value = ''
  try {
    const fd = new FormData()
    fd.append('file', migrationFile.value)
    const data = await api.post('/admin/migration/import', fd, { timeout: 600000 })
    migrationResult.value = data?.message || '完整迁移包导入完成'
    const counts = data?.counts || {}
    migrationCounts.value = Object.entries(counts)
      .map(([k, v]) => `${k}: ${v}`).join('\n')
    ElMessage.success(migrationResult.value)
    await reloadAll()
  } finally {
    migrationImporting.value = false
  }
}

async function downloadAudit(format) {
  const params = new URLSearchParams({ format })
  if (auditExportLimit.value) params.set('limit', String(auditExportLimit.value))
  if (auditExportDays.value) params.set('days', String(auditExportDays.value))
  if (auditClient.value) params.set('clientType', auditClient.value)
  await downloadFile(`/admin/audit/export?${params.toString()}`,
    `gbqlog-audit-${new Date().toISOString().slice(0, 10)}.${format}`)
}

const auditExportLimit = ref(500)
const auditExportDays = ref(0)
const auditClientOptions = [
  { value: 'WEB', label: '网页端' },
  { value: 'ANDROID', label: '安卓端' },
  { value: 'MINIPROGRAM', label: '微信小程序' },
  { value: 'API', label: '第三方 API' },
  { value: 'WAVELOG', label: 'Wavelog 接口' },
  { value: 'SYSTEM', label: '后台任务' },
  { value: 'UNKNOWN', label: '未识别' }
]

function auditClientLabel(type) {
  return auditClientOptions.find(c => c.value === type)?.label || '未识别'
}

function auditClientTagType(type) {
  if (type === 'WEB') return 'primary'
  if (type === 'ANDROID') return 'success'
  if (type === 'MINIPROGRAM') return 'success'
  if (type === 'API' || type === 'WAVELOG') return 'warning'
  return 'info'
}

function auditIpFull(row) {
  if (!row) return '—'
  return row.ipLocation ? `${row.ip || '—'}（${row.ipLocation}）` : (row.ip || '—')
}

async function exportConfig() {
  await downloadFile('/admin/migration/config/export',
    `gbqlog-config-${new Date().toISOString().slice(0, 10)}.json`)
  ElMessage.success('配置已导出')
}

async function importConfig() {
  if (!configFile.value) return
  try {
    await ElMessageBox.confirm(
      '导入会覆盖当前站点、SMTP、邮件模板、地图、QSL 图片库和用户偏好配置，是否继续？',
      '导入配置', { type: 'warning' })
  } catch {
    return
  }
  configImporting.value = true
  configResult.value = ''
  try {
    const fd = new FormData()
    fd.append('file', configFile.value)
    const data = await api.post('/admin/migration/config/import', fd, { timeout: 120000 })
    configResult.value = data?.message || '配置导入完成'
    ElMessage.success(configResult.value)
    await reloadAll()
  } finally {
    configImporting.value = false
  }
}

async function importNewSql() {
  if (!newSqlFile.value) return
  migrating.value = true
  migrateResult.value = ''
  try {
    const fd = new FormData()
    fd.append('file', newSqlFile.value)
    const data = await api.post('/setup/import-sql', fd, { timeout: 600000 })
    migrateResult.value = data?.message || `导入完成（QSO ${data?.qsoCount ?? 0} 条）`
    ElMessage.success(migrateResult.value)
    await reloadAll()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e.message || '导入失败')
  } finally {
    migrating.value = false
  }
}

async function importLegacy() {
  if (!legacyFile.value) return
  migrating.value = true
  migrateResult.value = ''
  try {
    const fd = new FormData()
    fd.append('file', legacyFile.value)
    fd.append('callsign', legacyCallsign.value || '')
    if (legacySuffix.value) fd.append('suffixStations', legacySuffix.value)
    const data = await api.post('/setup/import-legacy', fd, { timeout: 600000 })
    migrateResult.value = data?.message
      || `已导入 ${data?.qsoCount ?? 0} 条，台站 ${data?.stations ?? 0} 个`
    ElMessage.success(migrateResult.value)
    await reloadAll()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e.message || '导入失败')
  } finally {
    migrating.value = false
  }
}

const tab = ref('users')
const stats = ref({})

const users = ref([])
const adminCallsigns = ref([])
const adminCallsignInput = ref('')
const adminCallsignLoading = ref(false)
const adminCallsignSaving = ref(false)
const adminTransferVisible = ref(false)
const adminTransferSaving = ref(false)
const adminTransferSearching = ref(false)
const adminTransferTarget = ref(null)
const adminTransferUserId = ref(null)
const adminTransferCandidates = ref([])
const userKeyword = ref('')
const userPage = ref(1)
const userSize = ref(20)
const userTotal = ref(0)
const loadingUsers = ref(false)

const audits = ref([])
const auditAction = ref('')
const auditClient = ref('')
const auditPage = ref(1)
const auditSize = ref(20)
const auditTotal = ref(0)
const loadingAudit = ref(false)

const actions = [
  'LOGIN', 'REGISTER', 'QSO_CREATE', 'QSO_UPDATE', 'QSO_DELETE', 'QSO_IMPORT', 'QSO_EXPORT',
  'ADIF_IMPORT', 'ADIF_EXPORT', 'QSO_LINK_SEND', 'QSL_CREATE', 'QSL_ACTION', 'QSL_DELETE', 'CARD_EXCHANGE_SAVE',
  'CALLSIGN_CREATE', 'CALLSIGN_DELETE', 'DEVICE_CREATE', 'DEVICE_UPDATE', 'DEVICE_DELETE',
  'LOTW_UPLOAD', 'LOTW_DOWNLOAD', 'LOTW_ACCOUNT_SAVE', 'LOTW_ACCOUNT_DELETE',
  'CONFIG_MIGRATION_EXPORT', 'CONFIG_MIGRATION_IMPORT', 'CONFIG_MIGRATION_EXPORT',
  'FREQUENCY_CREATE', 'FREQUENCY_UPDATE', 'FREQUENCY_DELETE',
  'LOGBOOK_CREATE', 'LOGBOOK_UPDATE', 'LOGBOOK_DELETE', 'MEMBER_ADD', 'MEMBER_REMOVE',
  'STATION_CREATE', 'STATION_UPDATE', 'STATION_DELETE', 'ADMIN_UPDATE_USER',
  'MAIL_SETTINGS_SAVE', 'MAIL_SETTINGS_TEST', 'PUBLIC_ADDRESS_MAIL',
  'TOKEN_CREATE', 'TOKEN_DELETE', 'ADDRESS_UPDATE', 'SETTING_UPDATE',
  'CALLSIGN_TRANSFER', 'LOGBOOK_OWNERSHIP_REPAIR', 'DXCC_REBUILD'
]

onMounted(reloadAll)

async function reloadAll() {
    await Promise.all([loadStats(), loadUsers(), loadAudit(), loadDxcc(), loadMail(), loadMailTemplates(),
      loadMiniProgram(), loadRefdata(), loadSite(), loadRuntime()])
}

const dxcc = ref({})
const dxccChecking = ref(false)
const refdata = ref({})
const satRefreshing = ref(false)
const potaRefreshing = ref(false)

async function loadRefdata() {
  refdata.value = await api.get('/admin/refdata').catch(() => ({}))
}

async function pollJob(jobId) {
  for (let i = 0; i < 600; i++) {
    await new Promise((r) => setTimeout(r, 1500))
    const job = await api.get(`/admin/jobs/${jobId}`).catch(() => null)
    if (!job) continue
    if (job.status === 'SUCCESS') return job
    if (job.status === 'FAILED') throw new Error(job.message || '任务失败')
  }
  throw new Error('任务超时')
}

async function refreshSatellites() {
  satRefreshing.value = true
  try {
    const job = await api.post('/admin/refdata/satellite/refresh')
    const done = await pollJob(job.id)
    ElMessage.success(done.result?.message || '卫星数据已更新')
    await loadRefdata()
  } catch (e) {
    ElMessage.error(e.message || '卫星更新失败')
  } finally {
    satRefreshing.value = false
  }
}

async function refreshPota() {
  potaRefreshing.value = true
  try {
    const job = await api.post('/admin/refdata/pota/refresh')
    const done = await pollJob(job.id)
    ElMessage.success(done.result?.message || 'POTA 数据已更新')
    await loadRefdata()
  } catch (e) {
    ElMessage.error(e.message || 'POTA 更新失败')
  } finally {
    potaRefreshing.value = false
  }
}

const dxccTagType = computed(() => {
  switch (dxcc.value.status) {
    case 'SUCCESS': return 'success'
    case 'NOT_MODIFIED': return ''
    case 'FAILED': return 'danger'
    default: return 'info'
  }
})

async function loadDxcc() {
  try {
    dxcc.value = await api.get('/admin/dxcc')
  } catch (e) {
    dxcc.value = {}
  }
}

async function checkDxcc(force) {
  dxccChecking.value = true
  try {
    const job = await api.post('/admin/dxcc/update', null, { params: { force } })
    const done = await pollJob(job.id)
    const data = done.result || {}
    dxcc.value = data
    if (data.status === 'FAILED') {
      ElMessage.error(data.message || '更新失败')
    } else if (data.status === 'NOT_MODIFIED') {
      ElMessage.info('远端文件未变化，无需更新')
    } else {
      ElMessage.success(data.message || '已更新')
    }
    await loadDxcc()
  } catch (e) {
    ElMessage.error(e.message || 'DXCC 更新失败')
  } finally {
    dxccChecking.value = false
  }
}

// ---------- 微信小程序配置 ----------
const mpConfig = ref({})
const mpForm = ref({
  enabled: true, wechatRedirect: true, appId: '', appSecret: '', clearSecret: false,
  width: 430, envVersion: 'release', page: 'pages/gateway/gateway'
})
const mpEnvOptions = [
  { label: '正式版', value: 'release' },
  { label: '体验版', value: 'trial' },
  { label: '开发版', value: 'develop' }
]
const mpSaving = ref(false)
const mpTesting = ref(false)
const mpTestImage = ref('')
const mpStatusText = computed(() => {
  const c = mpConfig.value || {}
  if (c.available) return '运行中'
  if (c.configured) return c.enabled ? '已配置' : '已停用'
  return '未配置'
})
const mpSourceText = computed(() => {
  const s = mpConfig.value?.source
  if (s === 'DB') return '管理端配置'
  if (s === 'ENV') return '环境变量'
  return ''
})

function applyMiniProgramConfig(s) {
  mpConfig.value = s || {}
  const cfg = s || {}
  mpForm.value = {
    enabled: !!cfg.enabled,
    wechatRedirect: cfg.wechatRedirect !== false,
    appId: cfg.appId || '',
    appSecret: '',
    clearSecret: false,
    width: Number(cfg.width) || 430,
    envVersion: cfg.envVersion || 'release',
    page: cfg.page || 'pages/gateway/gateway'
  }
}

async function loadMiniProgram() {
  try {
    applyMiniProgramConfig(await api.get('/admin/miniprogram-settings'))
  } catch (e) {
    /* 拦截器已提示 */
  }
}

async function saveMiniProgram() {
  mpSaving.value = true
  try {
    const f = mpForm.value
    const saved = await api.put('/admin/miniprogram-settings', {
      enabled: String(!!f.enabled),
      wechatRedirect: String(!!f.wechatRedirect),
      appId: f.appId || '',
      appSecret: f.appSecret || '',
      clearSecret: f.clearSecret ? 'true' : 'false',
      width: String(f.width ?? ''),
      envVersion: f.envVersion || '',
      page: f.page || ''
    })
    applyMiniProgramConfig(saved)
    mpTestImage.value = ''
    ElMessage.success('微信小程序配置已保存')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    mpSaving.value = false
  }
}

async function testMiniProgram() {
  mpTesting.value = true
  try {
    const r = await api.post('/admin/miniprogram-settings/test')
    mpTestImage.value = r?.dataUrl || ''
    ElMessage.success('小程序码生成成功')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    mpTesting.value = false
  }
}

// ---------- SMTP 邮件设置 ----------
const mail = ref({ source: 'NONE' })
const mailForm = ref({ host: '', port: '', username: '', password: '', from: '', ssl: true, testTo: '' })
const mailSaving = ref(false)
const mailTesting = ref(false)
const mailTemplates = ref([])
const mailPlaceholders = ref([])
const templateType = ref('confirm')
const templateLang = ref('zh')
const mailTestLang = ref('zh')
const templateForm = ref({ subject: '', body: '' })
const templateSaving = ref(false)
const templateBodyRef = ref(null)
const templatePreviewing = ref(false)
const templatePreview = ref({})

async function loadMailTemplates() {
  try {
    const r = await api.get('/admin/mail-templates')
    mailTemplates.value = r?.templates || []
    mailPlaceholders.value = r?.placeholders || []
    if (!mailTemplates.value.some(t => t.type === templateType.value)) {
      templateType.value = mailTemplates.value[0]?.type || 'confirm'
    }
    applyTemplate()
  } catch (e) {
    ElMessage.error(e?.message || '邮件模板加载失败')
  }
}

function applyTemplate() {
  const t = mailTemplates.value.find(x => x.type === templateType.value)
  if (t) {
    const en = templateLang.value === 'en'
    templateForm.value.subject = (en ? t.subjectEn : t.subject) || ''
    templateForm.value.body = formatHtml((en ? t.bodyEn : t.body) || '')
  }
  loadTemplatePreview()
}

function placeholderToken(key) {
  return '{{' + key + '}}'
}

function insertPlaceholder(key) {
  const token = `{{${key}}}`
  const el = templateBodyRef.value?.$el?.querySelector('textarea')
  if (!el) {
    templateForm.value.body += token
    return
  }
  const start = el.selectionStart ?? templateForm.value.body.length
  const end = el.selectionEnd ?? templateForm.value.body.length
  templateForm.value.body = templateForm.value.body.slice(0, start)
    + token + templateForm.value.body.slice(end)
  requestAnimationFrame(() => {
    el.focus()
    el.setSelectionRange(start + token.length, start + token.length)
  })
}

function formatHtml(html) {
  if (!html) return ''
  try {
    return html_beautify(html, {
      indent_size: 2,
      preserve_newlines: true,
      max_preserve_newlines: 2,
      wrap_line_length: 0,
      end_with_newline: false
    })
  } catch {
    return html
  }
}

function formatTemplateBody() {
  templateForm.value.body = formatHtml(templateForm.value.body)
  ElMessage.success('HTML 已格式化')
}

async function loadTemplatePreview() {
  templatePreviewing.value = true
  try {
    templatePreview.value = await api.get(`/admin/mail-templates/${templateType.value}/preview`, { params: { lang: templateLang.value } })
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '预览加载失败')
  } finally {
    templatePreviewing.value = false
  }
}

async function saveTemplate() {
  templateSaving.value = true
  try {
    await api.put(`/admin/mail-templates/${templateType.value}`, {
      subject: templateForm.value.subject,
      body: templateForm.value.body,
      lang: templateLang.value
    })
    const t = mailTemplates.value.find(x => x.type === templateType.value)
    if (t) {
      if (templateLang.value === 'en') {
        t.subjectEn = templateForm.value.subject
        t.bodyEn = templateForm.value.body
      } else {
        t.subject = templateForm.value.subject
        t.body = templateForm.value.body
      }
    }
    ElMessage.success('邮件模板已保存并生效')
  } catch (e) {
    ElMessage.error(e?.message || '模板保存失败')
  } finally {
    templateSaving.value = false
  }
}

async function resetTemplate() {
  try {
    await ElMessageBox.confirm('恢复该模板的默认主题和正文？当前自定义内容会被删除。', '恢复默认模板', { type: 'warning' })
  } catch (e) { return }
  templateSaving.value = true
  try {
    await api.post(`/admin/mail-templates/${templateType.value}/reset`, { lang: templateLang.value })
    await loadMailTemplates()
    ElMessage.success('已恢复默认模板')
  } catch (e) {
    ElMessage.error(e?.message || '恢复失败')
  } finally {
    templateSaving.value = false
  }
}

async function loadMail() {
  try {
    const s = await api.get('/admin/mail-settings')
    mail.value = s
    if (s.source === 'DB') {
      mailForm.value.host = s.host || ''
      mailForm.value.port = String(s.port || '')
      mailForm.value.username = s.username || ''
      mailForm.value.from = s.from || ''
      mailForm.value.ssl = !!s.ssl
    }
    mailForm.value.password = ''
  } catch (e) {
    mail.value = { source: 'NONE' }
  }
}

async function saveMail() {
  mailSaving.value = true
  try {
    const body = {
      host: mailForm.value.host,
      port: mailForm.value.port,
      username: mailForm.value.username,
      // 密码留空=保持原值，输入 "-" 表示清除
      password: mailForm.value.password || '',
      from: mailForm.value.from,
      ssl: String(mailForm.value.ssl)
    }
    mail.value = await api.put('/admin/mail-settings', body)
    mailForm.value.password = ''
    ElMessage.success(mail.value.configured ? 'SMTP 配置已保存并生效' : '已保存（当前未配置 host，回落到环境变量）')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    mailSaving.value = false
  }
}

async function testMail() {
  if (!mailForm.value.testTo.trim()) {
    ElMessage.warning('请先填写测试收件邮箱')
    return
  }
  mailTesting.value = true
  try {
    await api.post('/admin/mail-settings/test', { email: mailForm.value.testTo.trim(), lang: mailTestLang.value })
    ElMessage.success('测试邮件已发送，请查收')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    mailTesting.value = false
  }
}

async function loadStats() {
  try {
    stats.value = await api.get('/admin/stats')
  } catch (e) {
    stats.value = {}
  }
}

async function loadAdminCallsigns() {
  adminCallsignLoading.value = true
  try {
    adminCallsigns.value = await api.get('/callsigns') || []
  } finally {
    adminCallsignLoading.value = false
  }
}

async function addAdminCallsign() {
  const callsign = (adminCallsignInput.value || '').trim().toUpperCase()
  if (!callsign) { ElMessage.warning('请输入呼号'); return }
  adminCallsignSaving.value = true
  try {
    await api.post('/callsigns', { callsign })
    ElMessage.success('呼号已添加')
    adminCallsignInput.value = ''
    await loadAdminCallsigns()
  } finally { adminCallsignSaving.value = false }
}

async function removeAdminCallsign(row) {
  try {
    await ElMessageBox.confirm(`解绑呼号 ${row.callsign}？该呼号下台站必须先处理。`, '解绑确认', { type: 'warning' })
  } catch { return }
  await api.delete(`/callsigns/${row.id}`)
  ElMessage.success('已解绑')
  await loadAdminCallsigns()
}

function openAdminTransfer(row) {
  adminTransferTarget.value = row
  adminTransferUserId.value = null
  adminTransferCandidates.value = []
  adminTransferVisible.value = true
}

async function searchAdminTransferUsers(keyword) {
  if (!keyword || !keyword.trim()) { adminTransferCandidates.value = []; return }
  adminTransferSearching.value = true
  try {
    adminTransferCandidates.value = await api.get('/logbooks/user-search', { params: { keyword: keyword.trim() } }) || []
  } finally { adminTransferSearching.value = false }
}

async function doAdminTransfer() {
  if (!adminTransferUserId.value) { ElMessage.warning('请选择目标账号'); return }
  adminTransferSaving.value = true
  try {
    await api.put(`/callsigns/${adminTransferTarget.value.id}/transfer`, { userId: adminTransferUserId.value })
    ElMessage.success('呼号归属已转移')
    adminTransferVisible.value = false
    await loadAdminCallsigns()
  } finally { adminTransferSaving.value = false }
}

async function loadUsers() {
  loadAdminCallsigns()
  loadingUsers.value = true
  try {
    const data = await api.get('/admin/users', {
      params: { keyword: userKeyword.value || undefined, page: userPage.value, size: userSize.value }
    })
    users.value = data.records
    userTotal.value = data.total
  } finally {
    loadingUsers.value = false
  }
}

function searchUsers() {
  userPage.value = 1
  loadUsers()
}

async function changeUser(row, patch) {
  await api.put(`/admin/users/${row.id}`, patch)
  ElMessage.success('已更新')
  await loadUsers()
}



async function resetPassword(row) {
  const { value } = await ElMessageBox.prompt(
    `为 ${row.nickname || row.username} 设置新密码（至少 8 位）`,
    '重置密码',
    { inputPlaceholder: '新密码', inputValidator: (v) => (v && v.length >= 8) || '至少 8 位' }
  )
  await api.post(`/admin/users/${row.id}/reset-password`, { password: value })
  ElMessage.success('密码已重置')
}

async function removeUser(row) {
  await ElMessageBox.confirm(`删除用户 ${row.username}？其数据将按级联规则清理。`, '删除确认', { type: 'warning' })
  await api.delete(`/admin/users/${row.id}`)
  ElMessage.success('已删除')
  await loadUsers()
  await loadStats()
}

async function loadAudit() {
  loadingAudit.value = true
  try {
    const data = await api.get('/admin/audit', {
      params: {
        action: auditAction.value || undefined,
        clientType: auditClient.value || undefined,
        page: auditPage.value,
        size: auditSize.value
      }
    })
    audits.value = data.records
    auditTotal.value = data.total
  } finally {
    loadingAudit.value = false
  }
}

function searchAudit() {
  auditPage.value = 1
  loadAudit()
}

</script>

<style scoped>
.asset-row { display: flex; gap: 8px; width: 100%; align-items: center; }

.intro-editor { width: 100%; }
.intro-preview {
  margin-top: 10px;
  padding: 10px 12px;
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}

.update-notes { white-space: pre-wrap; max-height: 260px; overflow: auto; margin-top: 12px; font-size: 12px; }
.runtime-pre {
  margin: 0;
  padding: 14px 16px;
  border-radius: 10px;
  background: #0f172a;
  color: #dbeafe;
  font: 13px/1.8 ui-monospace, SFMono-Regular, Menlo, monospace;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.ip-location {
  color: var(--muted);
  font-size: 12px;
}
.audit-actor,
.audit-client {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
  flex-wrap: wrap;
}
.audit-account,
.audit-version {
  font-size: 11px;
  max-width: 82px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ip-cell {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}
.migration-counts {
  margin: 12px 0 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--panel-soft);
  color: var(--muted);
  font: 12px/1.7 ui-monospace, SFMono-Regular, Menlo, monospace;
  white-space: pre-wrap;
  max-height: 220px;
  overflow: auto;
}

.addr-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.addr-stations {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.addr-station {
  display: flex;
  gap: 10px;
  align-items: baseline;
  font-size: 13px;
  padding: 6px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}
.addr-box .tip {
  font-size: 12px;
  line-height: 1.6;
  margin: 4px 0 0;
}

.admin-tabs :deep(.el-tabs__header) {
  margin: 18px 0 14px;
}

.dxcc-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
  margin-bottom: 14px;
}

.dxcc-item {
  border: 1px solid var(--border, #e4e7ed);
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--panel-2, #fafbfd);
}

.dxcc-item .stat-value {
  font-size: 22px;
  font-weight: 600;
  margin-top: 4px;
}

.dxcc-item .small-value {
  font-size: 13px;
  font-weight: 500;
}

.small-value {
  font-size: 12px;
}

@media (max-width: 1000px) {
  .dxcc-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 12px;
}
.user-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}
.user-cell span {
  font-size: 11.5px;
}
.tip {
  font-size: 12px;
  margin-top: 4px;
}

.migrate-title { margin: 18px 0 6px; font-size: 15px; }
.migrate-form { display: grid; grid-template-columns: 240px 1fr; gap: 10px; margin-bottom: 10px; }
@media (max-width: 720px) { .migrate-form { grid-template-columns: 1fr; } }

.update-progress-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.update-progress-title { min-width: 0; }
.update-version { color: var(--muted); font-size: 13px; font-weight: 500; }
.update-operation {
  margin-top: 4px;
  color: #0f172a;
  font-size: 16px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.update-percent {
  flex: none;
  color: #0f766e;
  font-size: 30px;
  font-weight: 700;
  line-height: 1;
  font-variant-numeric: tabular-nums;
}
.update-percent span { margin-left: 1px; color: var(--muted); font-size: 14px; font-weight: 500; }
.update-transfer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  margin-top: 12px;
  padding: 9px 11px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #f8fafc;
  color: #475569;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.update-transfer-name {
  max-width: 100%;
  overflow: hidden;
  color: #0f172a;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.update-steps {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 9px 10px;
  margin-top: 14px;
}
.update-step {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.3;
}
.update-step-dot {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #f1f5f9;
  color: #94a3b8;
  font-size: 11px;
  font-weight: 600;
}
.update-step.active { color: #0f172a; font-weight: 600; }
.update-step.active .update-step-dot { background: #ccfbf1; color: #0f766e; }
.update-step.done { color: #475569; }
.update-step.done .update-step-dot { background: #dcfce7; color: #15803d; }
@media (max-width: 560px) { .update-steps { grid-template-columns: repeat(2, minmax(0, 1fr)); } }

.update-terminal-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  color: #334155;
  font-size: 13px;
}
.update-terminal {
  background: #0f172a;
  color: #cbd5e1;
  border-radius: 8px;
  padding: 14px;
  max-height: 220px;
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  margin: 0;
}
.update-error {
  color: #dc2626;
  font-size: 12px;
  margin-top: 8px;
}

.placeholder-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 180px;
  overflow: auto;
}
.placeholder-list .el-button { margin: 0; }
.placeholder-key {
  margin-left: 4px;
  opacity: .65;
  font-size: 10px;
}

.update-restart-hint {
  margin-top: 10px;
  padding: 10px 12px;
  border-radius: 8px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e3a8a;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.update-spinner {
  width: 12px;
  height: 12px;
  border: 2px solid #93c5fd;
  border-top-color: #1d4ed8;
  border-radius: 50%;
  display: inline-block;
  animation: update-spin .8s linear infinite;
}
@keyframes update-spin { to { transform: rotate(360deg); } }

.mail-editor-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(360px, 44%); gap: 18px; align-items: start; }
.template-preview { border: 1px solid var(--line); border-radius: 12px; overflow: hidden; background: #f8fafc; }
.template-preview-head { display: flex; justify-content: space-between; gap: 8px; padding: 10px 14px; background: #fff; border-bottom: 1px solid var(--line); }
.template-preview-subject { padding: 10px 14px; font-weight: 600; background: #fff; border-bottom: 1px solid var(--line); font-size: 13px; }
.template-preview-body { max-height: 720px; overflow: auto; padding: 0; background: #f1f5f9; }
.template-preview-body :deep(img) { max-width: 100%; }
@media (max-width: 1200px) { .mail-editor-grid { grid-template-columns: 1fr; } }

.mp-status-row { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.mp-test-preview {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 12px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 12px;
  max-width: 640px;
}
.mp-test-preview img {
  width: 132px;
  height: 132px;
  object-fit: contain;
  border-radius: 10px;
  background: #fff;
  border: 1px solid var(--line);
}
</style>
