<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.resources') }}</h2>
        <p class="page-sub">维护台站、电台设备、常用频率与呼号绑定。呼号前后缀请在台站上配置。</p>
      </div>
    </div>

    <el-tabs v-model="tab" class="res-tabs">
      <!-- 台站 -->
      <el-tab-pane label="台站" name="station">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <span class="count-hint">共 {{ stations.length }} 个台站</span>
            <div class="spacer"></div>
            <el-button :icon="Refresh" @click="loadStations">刷新</el-button>
            <el-button type="primary" :icon="Plus" @click="openStation()">新建台站</el-button>
          </div>
          <el-table :data="pagedStations" v-loading="loadingStation" style="width: 100%">
            <el-table-column label="使用呼号" width="160">
              <template #default="{ row }">
                <span class="mono strong">{{ row.callsign }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="name" label="台站名称" min-width="160" show-overflow-tooltip />
            <el-table-column prop="grid" label="网格" width="100">
              <template #default="{ row }"><span class="mono">{{ row.grid || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="CQ / ITU" width="110">
              <template #default="{ row }">
                <span class="mono">{{ row.cqZone ?? '—' }} / {{ row.ituZone ?? '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="经纬度" width="190">
              <template #default="{ row }">
                <span class="mono muted">{{ fmt(row.latitude) }}, {{ fmt(row.longitude) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="DXCC" min-width="130" show-overflow-tooltip>
          <template #default="{ row }"><CountryTag :item="row" /></template>
        </el-table-column>
            <el-table-column prop="qth" label="QTH" min-width="140" show-overflow-tooltip />
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="openStation(row)">编辑</el-button>
                <el-button text type="danger" size="small" @click="removeStation(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="stations.length" class="res-pager">
            <el-pagination v-model:current-page="stationPage" v-model:page-size="stationPageSize"
                           :total="stations.length" :page-sizes="[10, 20, 50, 100]"
                           layout="total, sizes, prev, pager, next" small />
          </div>
        </div>
      </el-tab-pane>

      <!-- 设备 -->
      <el-tab-pane label="设备" name="device">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <span class="count-hint">共 {{ devices.length }} 台设备</span>
            <div class="spacer"></div>
            <el-button :icon="Refresh" @click="loadDevices">刷新</el-button>
            <el-button type="primary" :icon="Plus" @click="openDevice()">新增设备</el-button>
          </div>
          <el-table :data="pagedDevices" v-loading="loadingDevice" style="width: 100%">
            <el-table-column prop="dno" label="编号" width="110">
              <template #default="{ row }"><span class="mono">{{ row.dno }}</span></template>
            </el-table-column>
            <el-table-column prop="name" label="设备名称" min-width="160" />
            <el-table-column prop="deviceType" label="类型" width="130" />
            <el-table-column prop="serialNo" label="序列号" width="150">
              <template #default="{ row }"><span class="mono muted">{{ row.serialNo || '—' }}</span></template>
            </el-table-column>
            <el-table-column prop="note" label="备注" min-width="140" show-overflow-tooltip />
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="openDevice(row)">编辑</el-button>
                <el-button text type="danger" size="small" @click="removeDevice(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="devices.length" class="res-pager">
            <el-pagination v-model:current-page="devicePage" v-model:page-size="devicePageSize"
                           :total="devices.length" :page-sizes="[10, 20, 50, 100]"
                           layout="total, sizes, prev, pager, next" small />
          </div>
        </div>
      </el-tab-pane>

      <!-- 频率预设 -->
      <el-tab-pane label="频率预设" name="freq">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <span class="count-hint">共 {{ presets.length }} 条预设</span>
            <div class="spacer"></div>
            <el-button :icon="Refresh" @click="loadPresets">刷新</el-button>
            <el-button type="primary" :icon="Plus" @click="openPreset()">新增预设</el-button>
          </div>
          <el-table :data="pagedPresets" v-loading="loadingPreset" style="width: 100%">
            <el-table-column prop="name" label="名称" min-width="160" />
            <el-table-column label="发射频率" width="140">
              <template #default="{ row }"><span class="mono">{{ fmtFreq(row.freqTx) }}</span></template>
            </el-table-column>
            <el-table-column label="接收频率" width="140">
              <template #default="{ row }"><span class="mono">{{ fmtFreq(row.freqRx) }}</span></template>
            </el-table-column>
            <el-table-column prop="mode" label="模式" width="110" />
            <el-table-column prop="note" label="备注" min-width="160" show-overflow-tooltip />
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="openPreset(row)">编辑</el-button>
                <el-button text type="danger" size="small" @click="removePreset(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="presets.length" class="res-pager">
            <el-pagination v-model:current-page="presetPage" v-model:page-size="presetPageSize"
                           :total="presets.length" :page-sizes="[10, 20, 50, 100]"
                           layout="total, sizes, prev, pager, next" small />
          </div>
        </div>
      </el-tab-pane>

      <!-- 呼号 -->
      <el-tab-pane label="呼号" name="callsign">
        <div class="cs-grid">
          <div class="panel panel-pad">
            <h3 class="chart-title">{{ auth.isAdmin ? '已配置呼号' : '我的呼号' }}</h3>
            <el-table :data="pagedCallsigns" v-loading="loadingCallsign" size="small" style="width: 100%">
              <el-table-column label="呼号" width="130">
                <template #default="{ row }"><span class="mono strong">{{ row.callsign }}</span></template>
              </el-table-column>
              <el-table-column v-if="auth.isAdmin" label="归属账号" min-width="120">
                <template #default="{ row }">
                  <span class="muted">{{ usernameOf(row.userId) }}</span>
                </template>
              </el-table-column>
              <el-table-column v-if="auth.isAdmin" label="操作" align="right" width="170">
                <template #default="{ row }">
                  <el-button text type="primary" size="small" @click="openTransfer(row)">{{ t('resources.transfer') }}</el-button>
                  <el-button text type="danger" size="small" @click="removeCallsign(row)">解绑</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="callsigns.length" class="res-pager">
              <el-pagination v-model:current-page="callsignPage" v-model:page-size="callsignPageSize"
                             :total="callsigns.length" :page-sizes="[10, 20, 50, 100]"
                             layout="total, sizes, prev, pager, next" small />
            </div>

            <div v-if="auth.isAdmin" class="apply-box">
              <el-input v-model="applyCallsign" placeholder="输入执照呼号，如 N0CALL" class="mono" @keyup.enter="doApply" />
              <el-button type="primary" :loading="applying" @click="doApply">添加呼号</el-button>
            </div>
            <p class="muted tip">
              先添加呼号，再新建台站。呼号前后缀请在台站上配置。
            </p>
          </div>

          <div class="panel panel-pad">
            <h3 class="chart-title">呼号前后缀说明</h3>
            <ul class="affix-doc">
              <li><code class="mono">N0CALL</code> —— 执照呼号本体，日志簿以此命名</li>
              <li><code class="mono">N0CALL/5</code> —— 在 5 区操作（江西示例城市示例湿地公园、示例大学）</li>
              <li><code class="mono">N0CALL/P</code> —— 便携台；<code class="mono">/M</code> 移动台</li>
            </ul>
            <p class="muted tip">
              前缀、后缀在台站里填写。
            </p>
          </div>
        </div>
      </el-tab-pane>
      <el-tab-pane label="卡片图片" name="qslImages">
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 12px">
            <span class="count-hint">管理 QSL 卡面图片；发卡时按编号选择</span>
            <div class="spacer"></div>
            <el-button @click="loadQslImages">刷新</el-button>
            <el-button type="primary" @click="openQslImage()">新增图片</el-button>
          </div>
          <el-table :data="pagedQslImages" size="small" style="width: 100%">
            <el-table-column label="预览" width="120">
              <template #default="{ row }">
                <el-image v-if="row.imageUrl" :src="row.imageUrl" fit="cover"
                          style="width: 92px; height: 58px; border-radius: 4px"
                          :preview-src-list="[row.imageUrl]" preview-teleported />
                <span v-else class="muted">无图</span>
              </template>
            </el-table-column>
            <el-table-column prop="code" label="编号" width="130" />
            <el-table-column prop="name" label="名称" min-width="160" show-overflow-tooltip />
            <el-table-column prop="note" label="备注" min-width="180" show-overflow-tooltip />
            <el-table-column label="操作" width="150">
              <template #default="{ row }">
                <el-button text size="small" @click="openQslImage(row)">编辑</el-button>
                <el-button text type="danger" size="small" @click="removeQslImage(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="qslImages.length" class="res-pager">
            <el-pagination v-model:current-page="qslImagePage" v-model:page-size="qslImagePageSize"
                           :total="qslImages.length" :page-sizes="[10, 20, 50, 100]"
                           layout="total, sizes, prev, pager, next" small />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 呼号转移归属（仅系统管理员） -->
    <el-dialog v-model="transferVisible" :title="t('resources.transferTitle')" width="460px" destroy-on-close>
      <el-form label-width="88px">
        <el-form-item :label="t('resources.transferTarget')">
          <el-select v-model="transferUserId" filterable remote clearable reserve-keyword
                     :remote-method="searchTransferUsers" :loading="transferSearching"
                     :placeholder="t('resources.transferTargetPlaceholder')" style="width: 100%">
            <el-option v-for="u in transferCandidates" :key="u.id" :value="u.id"
                       :label="`${u.nickname || u.username} (${u.username})`" />
          </el-select>
        </el-form-item>
      </el-form>
      <p class="muted tip">{{ t('resources.transferHint') }}</p>
      <el-alert type="warning" :closable="false" class="transfer-warn" :title="t('resources.transferConsequence')" />
      <template #footer>
        <el-button @click="transferVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="transferring" @click="doTransfer">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>

    <!-- 台站表单 -->
    <el-dialog v-model="stationVisible" :title="stationForm.id ? '编辑台站' : '新建台站'" width="640px" destroy-on-close>
      <el-form :model="stationForm" label-width="96px">
        <div class="grid-2">
          <el-form-item label="执照呼号" required>
            <el-select v-model="stationForm.baseCallsign" filterable allow-create default-first-option
                       style="width: 100%" placeholder="N0CALL">
              <el-option v-for="c in verifiedCallsigns" :key="c.id" :label="c.callsign" :value="c.callsign" />
            </el-select>
          </el-form-item>
          <el-form-item label="台站名称" required>
            <el-input v-model="stationForm.name" placeholder="例如：家中固定台" />
          </el-form-item>
          <el-form-item label="QTH">
            <el-input v-model="stationForm.qth" placeholder="江西省示例城市市" />
          </el-form-item>
          <el-form-item label="网格 / 经纬度" style="grid-column: 1 / -1">
            <GridCoordInput v-model:grid="stationForm.grid"
                            v-model:lat="stationForm.latitude"
                            v-model:lon="stationForm.longitude"
                            :show-locate="true" />
          </el-form-item>
        </div>
        <el-form-item label="详细地址">
          <el-input v-model="stationForm.address" placeholder="QSL 回邮地址" />
        </el-form-item>
        <div class="grid-2">
          <el-form-item label="省 / 州">
            <el-select v-model="stationForm.state" filterable allow-create clearable
                       placeholder="选择中国省份，或输入其他地区" style="width: 100%"
                       @change="applyProvinceZone">
              <el-option v-for="p in chinaProvinces" :key="p" :label="p" :value="p" />
            </el-select>
          </el-form-item>
          <el-form-item label="IOTA">
            <el-input v-model="stationForm.iota" class="mono" placeholder="如 AS-131（可选）" />
          </el-form-item>
          <el-form-item label="POTA">
            <el-input v-model="stationForm.potaRef" class="mono" placeholder="如 CN-0954（可选）" />
          </el-form-item>
        </div>
        <div class="grid-2">
          <el-form-item label="CQ 区">
            <el-input-number v-model="stationForm.cqZone" :min="1" :max="40" :controls="false"
                             style="width: 100%" placeholder="如 24" />
          </el-form-item>
          <el-form-item label="ITU 区">
            <el-input-number v-model="stationForm.ituZone" :min="1" :max="90" :controls="false"
                             style="width: 100%" placeholder="如 44" />
          </el-form-item>
        </div>
        <el-divider>台站默认电台配置</el-divider>
        <div class="grid-2">
          <el-form-item label="默认设备">
            <el-select v-model="stationForm.defaultDeviceId" clearable filterable
                       placeholder="选择设备（可选）" style="width: 100%">
              <el-option v-for="d in devices" :key="d.id"
                         :label="`${d.name}${d.dno ? ' · ' + d.dno : ''}`" :value="d.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="默认功率 (W)">
            <el-input-number v-model="stationForm.defaultPowerWatts" :min="0" :max="100000"
                             :precision="1" :controls="false" style="width: 100%"
                             placeholder="如 100" />
          </el-form-item>
          <el-form-item label="默认天线" style="grid-column: 1 / -1">
            <el-input v-model="stationForm.defaultAntenna" placeholder="如 DP 20m / Yagi" />
          </el-form-item>
        </div>
        <el-divider>呼号前后缀</el-divider>
        <div class="grid-2">
          <el-form-item label="前缀">
            <el-input v-model="stationForm.callsignPrefix" class="mono" placeholder="留空表示不加，如 5" />
          </el-form-item>
          <el-form-item label="后缀">
            <el-input v-model="stationForm.callsignSuffix" class="mono" placeholder="留空表示不加，如 5 / P" />
          </el-form-item>
        </div>
        <el-alert type="info" :closable="false" class="affix-preview">
          <span class="muted">本台站实际使用呼号：</span>
          <b class="mono">{{ stationFullCallsign || '—' }}</b>
          <span class="muted">　日志簿：</span>
          <b class="mono">{{ stationForm.baseCallsign || '—' }}</b>
        </el-alert>
        <el-form-item label="备注">
          <el-input v-model="stationForm.note" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="stationVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingStation" @click="saveStation">保存</el-button>
      </template>
    </el-dialog>

    <!-- 设备表单 -->
    <el-dialog v-model="deviceVisible" :title="deviceForm.id ? '编辑设备' : '新增设备'" width="560px" destroy-on-close>
      <el-form :model="deviceForm" label-width="88px">
        <div class="grid-2">
          <el-form-item label="设备编号" required>
            <el-input v-model="deviceForm.dno" class="mono" placeholder="IC-7300" />
          </el-form-item>
          <el-form-item label="设备名称" required>
            <el-input v-model="deviceForm.name" placeholder="主力短波机" />
          </el-form-item>
          <el-form-item label="类型">
            <el-input v-model="deviceForm.deviceType" placeholder="HF / VHF / 手台" />
          </el-form-item>
          <el-form-item label="序列号">
            <el-input v-model="deviceForm.serialNo" class="mono" />
          </el-form-item>
        </div>
        <el-form-item label="天馈">
          <el-input v-model="deviceForm.antenna" placeholder="DP 20m / Yagi" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="deviceForm.note" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="deviceVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingDevice" @click="saveDevice">保存</el-button>
      </template>
    </el-dialog>

    <!-- 频率预设表单 -->
    <el-dialog v-model="presetVisible" :title="presetForm.id ? '编辑预设' : '新增预设'" width="520px" destroy-on-close>
      <el-form :model="presetForm" label-width="96px">
        <el-form-item label="名称" required>
          <el-input v-model="presetForm.name" placeholder="FT8 20m 常用" />
        </el-form-item>
        <div class="grid-2">
          <el-form-item label="发射 (MHz)">
            <el-input v-model="presetForm.freqTx" placeholder="14.074" />
          </el-form-item>
          <el-form-item label="接收 (MHz)">
            <el-input v-model="presetForm.freqRx" placeholder="14.074" />
          </el-form-item>
        </div>
        <el-form-item label="模式">
          <el-select v-model="presetForm.mode" filterable allow-create clearable style="width: 100%">
            <el-option v-for="m in app.modes" :key="m.name" :label="m.name" :value="m.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="presetForm.note" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="presetVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingPreset" @click="savePreset">保存</el-button>
      </template>
    </el-dialog>
  </div>

    <el-dialog v-model="qslImageVisible" :title="qslImageForm.id ? '编辑卡片图片' : '新增卡片图片'" width="540px">
      <el-form :model="qslImageForm" label-width="80px">
        <el-form-item label="编号"><el-input v-model="qslImageForm.code" class="mono" placeholder="如 240701" /></el-form-item>
        <el-form-item label="名称"><el-input v-model="qslImageForm.name" placeholder="缺省同编号" /></el-form-item>
        <el-form-item label="图片">
          <el-upload :auto-upload="false" :show-file-list="false" accept="image/*"
                     :on-change="uploadQslImage">
            <el-button>上传图片</el-button>
          </el-upload>
          <el-input v-model="qslImageForm.imageUrl" placeholder="上传后自动填入，也可填 URL"
                    style="margin-top: 8px" />
          <el-image v-if="qslImageForm.imageUrl" :src="qslImageForm.imageUrl" fit="contain"
                    style="max-height: 160px; margin-top: 8px"
                    :preview-src-list="[qslImageForm.imageUrl]" preview-teleported />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="qslImageForm.note" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="qslImageVisible = false">取消</el-button>
        <el-button type="primary" :loading="qslImageSaving" @click="saveQslImage">保存</el-button>
      </template>
    </el-dialog>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import api from '@/api'
import { useAppStore } from '@/store/app'
import { useAuthStore } from '@/store/auth'
import { utcToLocal } from '@/utils/format'
import CountryTag from '@/components/CountryTag.vue'
import GridCoordInput from '@/components/GridCoordInput.vue'

const { t } = useI18n()
const app = useAppStore()
const auth = useAuthStore()
const tab = ref('station')

const stations = ref([])
const devices = ref([])
const presets = ref([])
const callsigns = ref([])
// 管理员要看到呼号归属哪个账号，非管理员不需要拉这份列表
const users = ref([])
const loadingStation = ref(false)
const loadingDevice = ref(false)
const loadingPreset = ref(false)
const loadingCallsign = ref(false)

const stationVisible = ref(false)
const deviceVisible = ref(false)
const presetVisible = ref(false)
const savingStation = ref(false)
const savingDevice = ref(false)
const savingPreset = ref(false)
const applying = ref(false)
const applyCallsign = ref('')

// 呼号转移归属：选目标账号 → 二次确认 → PUT /callsigns/{id}/transfer
const transferVisible = ref(false)
const transferring = ref(false)
const transferSearching = ref(false)
const transferTarget = ref(null)
const transferUserId = ref(null)
const transferCandidates = ref([])

const chinaProvinces = [
  '北京市', '天津市', '上海市', '重庆市',
  '河北省', '山西省', '辽宁省', '吉林省', '黑龙江省',
  '江苏省', '浙江省', '安徽省', '福建省', '江西省', '山东省',
  '河南省', '湖北省', '湖南省', '广东省', '海南省',
  '四川省', '贵州省', '云南省', '陕西省', '甘肃省', '青海省',
  '内蒙古自治区', '广西壮族自治区', '西藏自治区', '宁夏回族自治区', '新疆维吾尔自治区'
]

// 中国省份 → TQSL 允许的 CQ/ITU（多分区取第一个合法值）
const PROVINCE_ZONES = {
  北京市: [24, 44], 天津市: [24, 44], 上海市: [24, 44], 重庆市: [24, 43],
  河北省: [24, 44], 山西省: [24, 44], 辽宁省: [24, 44], 吉林省: [24, 33],
  黑龙江省: [24, 33], 江苏省: [24, 44], 浙江省: [24, 44], 安徽省: [24, 44],
  福建省: [24, 44], 江西省: [24, 44], 山东省: [24, 44], 河南省: [24, 44],
  湖北省: [24, 43], 湖南省: [24, 43], 广东省: [24, 44], 海南省: [24, 44],
  四川省: [24, 43], 贵州省: [24, 43], 云南省: [24, 43], 陕西省: [24, 43],
  甘肃省: [23, 43], 青海省: [23, 43], 内蒙古自治区: [23, 33],
  广西壮族自治区: [24, 43], 西藏自治区: [23, 42], 宁夏回族自治区: [23, 43],
  新疆维吾尔自治区: [23, 42]
}

function applyProvinceZone() {
  const z = PROVINCE_ZONES[stationForm.state]
  if (z) {
    stationForm.cqZone = z[0]
    stationForm.ituZone = z[1]
  }
}

const stationPage = ref(1)
const stationPageSize = ref(10)
const devicePage = ref(1)
const devicePageSize = ref(10)
const presetPage = ref(1)
const presetPageSize = ref(10)
const callsignPage = ref(1)
const callsignPageSize = ref(10)
const qslImagePage = ref(1)
const qslImagePageSize = ref(10)

function pageRows(list, page, size) {
  const start = (page - 1) * size
  return list.slice(start, start + size)
}

const pagedStations = computed(() => pageRows(stations.value, stationPage.value, stationPageSize.value))
const pagedDevices = computed(() => pageRows(devices.value, devicePage.value, devicePageSize.value))
const pagedPresets = computed(() => pageRows(presets.value, presetPage.value, presetPageSize.value))
const pagedCallsigns = computed(() => pageRows(callsigns.value, callsignPage.value, callsignPageSize.value))
const pagedQslImages = computed(() => pageRows(qslImages.value, qslImagePage.value, qslImagePageSize.value))

const stationForm = reactive(blankStation())
const deviceForm = reactive(blankDevice())
const presetForm = reactive(blankPreset())

const verifiedCallsigns = computed(() => callsigns.value.filter((c) => c.verified))

/** 拼出本台站实际使用的完整呼号：前缀 + 本体 + 后缀。 */
const stationFullCallsign = computed(() => {
  const base = (stationForm.baseCallsign || '').trim().toUpperCase()
  if (!base) return ''
  let p = (stationForm.callsignPrefix || '').trim().toUpperCase()
  let s = (stationForm.callsignSuffix || '').trim().toUpperCase()
  if (p && !p.endsWith('/')) p += '/'
  if (s && !s.startsWith('/')) s = '/' + s
  return p + base + s
})

function blankStation() {
  return {
    id: null, callsign: '', baseCallsign: '', callsignPrefix: '', callsignSuffix: '',
    name: '', grid: '', latitude: '', longitude: '', qth: '', address: '', note: '', state: '', cqZone: null, ituZone: null, iota: '', potaRef: '',
    defaultDeviceId: null, defaultAntenna: '', defaultPowerWatts: null
  }
}
function blankDevice() {
  return { id: null, dno: '', name: '', serialNo: '', deviceType: '', note: '' }
}
function blankPreset() {
  return { id: null, name: '', freqTx: '', freqRx: '', mode: 'SSB', note: '' }
}

const fmt = (v) => (v === null || v === undefined || v === '' ? '—' : Number(v).toFixed(4))
const fmtFreq = (v) => (v === null || v === undefined || v === '' ? '—' : `${Number(v).toFixed(4)} MHz`)

const usernameOf = (userId) => {
  const u = users.value.find((x) => x.id === userId)
  return u ? (u.nickname || u.username) : '—'
}

onMounted(async () => {
  await app.loadMeta()
  await Promise.all([loadStations(), loadDevices(), loadPresets(), loadCallsigns(), loadQslImages()])
  if (auth.isAdmin) {
    try {
      const page = await api.get('/admin/users', { params: { page: 1, size: 200 } })
      users.value = page.records || []
    } catch { /* 拿不到就只显示呼号，不影响主要功能 */ }
  }
})

const qslImages = ref([])
const qslImageVisible = ref(false)
const qslImageSaving = ref(false)
const qslImageForm = reactive({ id: null, code: '', name: '', imageUrl: '', note: '' })

async function loadQslImages() {
  qslImagePage.value = 1
  qslImages.value = await api.get('/qsl-images').catch(() => [])
}

function openQslImage(row) {
  Object.assign(qslImageForm, row || { id: null, code: '', name: '', imageUrl: '', note: '' })
  qslImageVisible.value = true
}

async function uploadQslImage(file) {
  const raw = file?.raw || file
  if (!raw) return
  const fd = new FormData()
  fd.append('file', raw)
  try {
    const data = await api.post('/qsl-images/upload', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
    qslImageForm.imageUrl = typeof data === 'string' ? data : (data.url || data.imageUrl || '')
    ElMessage.success('图片已上传，记得保存')
  } catch (e) {
    ElMessage.error(e.message || '上传失败')
  }
}

async function saveQslImage() {
  if (!qslImageForm.code) {
    ElMessage.warning('请填写编号')
    return
  }
  qslImageSaving.value = true
  try {
    const payload = { code: qslImageForm.code, name: qslImageForm.name,
      imageUrl: qslImageForm.imageUrl, note: qslImageForm.note }
    if (qslImageForm.id) await api.put(`/qsl-images/${qslImageForm.id}`, payload)
    else await api.post('/qsl-images', payload)
    ElMessage.success('已保存')
    qslImageVisible.value = false
    await loadQslImages()
  } finally {
    qslImageSaving.value = false
  }
}

async function removeQslImage(row) {
  await ElMessageBox.confirm(`删除卡片图片「${row.code}」？`, '删除确认', { type: 'warning' })
  await api.delete(`/qsl-images/${row.id}`)
  ElMessage.success('已删除')
  await loadQslImages()
}

async function loadStations() {
  stationPage.value = 1
  loadingStation.value = true
  try {
    stations.value = await api.get('/stations')
  } finally {
    loadingStation.value = false
  }
}
async function loadDevices() {
  devicePage.value = 1
  loadingDevice.value = true
  try {
    devices.value = await api.get('/devices')
  } finally {
    loadingDevice.value = false
  }
}
async function loadPresets() {
  presetPage.value = 1
  loadingPreset.value = true
  try {
    presets.value = await api.get('/frequency-presets')
  } finally {
    loadingPreset.value = false
  }
}
async function loadCallsigns() {
  callsignPage.value = 1
  loadingCallsign.value = true
  try {
    callsigns.value = await api.get('/callsigns')
  } finally {
    loadingCallsign.value = false
  }
}
/** 老数据只有 callsign 一列，编辑时把前后缀剥出来回填到新字段上。 */
function splitCallsign(callsign, knownBase) {
  const full = (callsign || '').trim().toUpperCase()
  const base = (knownBase || '').trim().toUpperCase()
  if (base && full.includes(base)) {
    const i = full.indexOf(base)
    return {
      base,
      prefix: full.substring(0, i),
      suffix: full.substring(i + base.length)
    }
  }
  if (!full.includes('/')) return { base: full, prefix: '', suffix: '' }
  const i = full.indexOf('/')
  return { base: full.substring(0, i), prefix: '', suffix: full.substring(i) }
}

function openStation(row) {
  // 先重置表单：接口对 null 字段可能直接不返回，直接合并会把上一个台站
  // 的默认设备/天馈/功率残留下来，看起来像“所有台站都被配成了同一个默认电台”。
  Object.assign(stationForm, blankStation())
  if (row) {
    const affix = splitCallsign(row.callsign, row.baseCallsign)
    Object.assign(stationForm, {
      ...row,
      baseCallsign: row.baseCallsign || affix.base,
      callsignPrefix: row.callsignPrefix || affix.prefix,
      callsignSuffix: row.callsignSuffix || affix.suffix,
      latitude: row.latitude ?? '',
      longitude: row.longitude ?? '',
      defaultDeviceId: row.defaultDeviceId ?? null,
      defaultAntenna: row.defaultAntenna || '',
      defaultPowerWatts: row.defaultPowerWatts ?? null,
      cqZone: row.cqZone ?? null,
      ituZone: row.ituZone ?? null
    })
  }
  stationVisible.value = true
}



async function saveStation() {
  if (!stationForm.baseCallsign || !stationForm.name) {
    ElMessage.warning('执照呼号与台站名称为必填项')
    return
  }
  savingStation.value = true
  try {
    const payload = {
      ...stationForm,
      // callsign 是派生列：服务端会按 本体+前后缀 重算，这里也要传一份保证老接口兼容
      callsign: stationFullCallsign.value,
      latitude: stationForm.latitude === '' ? null : Number(stationForm.latitude),
      longitude: stationForm.longitude === '' ? null : Number(stationForm.longitude),
      defaultPowerWatts: stationForm.defaultPowerWatts == null || stationForm.defaultPowerWatts === ''
        ? null : Number(stationForm.defaultPowerWatts)
    }
    if (stationForm.id) {
      await api.put(`/stations/${stationForm.id}`, payload)
      ElMessage.success('已保存')
    } else {
      await api.post('/stations', payload)
      ElMessage.success('台站已创建')
    }
    stationVisible.value = false
    await loadStations()
    await app.loadLogbooks()
  } finally {
    savingStation.value = false
  }
}

async function removeStation(row) {
  await ElMessageBox.confirm(`删除台站「${row.name}」？其下日志簿需先处理。`, '删除确认', { type: 'warning' })
  await api.delete(`/stations/${row.id}`)
  ElMessage.success('已删除')
  await loadStations()
}

function openDevice(row) {
  Object.assign(deviceForm, row ? { ...row } : blankDevice())
  deviceVisible.value = true
}

async function saveDevice() {
  if (!deviceForm.dno || !deviceForm.name) {
    ElMessage.warning('设备编号与名称为必填项')
    return
  }
  savingDevice.value = true
  try {
    if (deviceForm.id) {
      await api.put(`/devices/${deviceForm.id}`, { ...deviceForm })
    } else {
      await api.post('/devices', { ...deviceForm })
    }
    ElMessage.success('已保存')
    deviceVisible.value = false
    await loadDevices()
  } finally {
    savingDevice.value = false
  }
}

async function removeDevice(row) {
  await ElMessageBox.confirm(`删除设备「${row.name}」？`, '删除确认', { type: 'warning' })
  await api.delete(`/devices/${row.id}`)
  ElMessage.success('已删除')
  await loadDevices()
}

function openPreset(row) {
  Object.assign(presetForm, row ? { ...row, freqTx: row.freqTx ?? '', freqRx: row.freqRx ?? '' } : blankPreset())
  presetVisible.value = true
}

async function savePreset() {
  if (!presetForm.name) {
    ElMessage.warning('名称不能为空')
    return
  }
  savingPreset.value = true
  try {
    const payload = {
      ...presetForm,
      freqTx: presetForm.freqTx === '' ? null : Number(presetForm.freqTx),
      freqRx: presetForm.freqRx === '' ? null : Number(presetForm.freqRx)
    }
    if (presetForm.id) {
      await api.put(`/frequency-presets/${presetForm.id}`, payload)
    } else {
      await api.post('/frequency-presets', payload)
    }
    ElMessage.success('已保存')
    presetVisible.value = false
    await loadPresets()
  } finally {
    savingPreset.value = false
  }
}

async function removePreset(row) {
  await ElMessageBox.confirm(`删除预设「${row.name}」？`, '删除确认', { type: 'warning' })
  await api.delete(`/frequency-presets/${row.id}`)
  ElMessage.success('已删除')
  await loadPresets()
}

/** 系统管理员预先配置呼号，无需审批。 */
async function doApply() {
  const value = (applyCallsign.value || '').trim().toUpperCase()
  if (!value) {
    ElMessage.warning('请输入呼号')
    return
  }
  applying.value = true
  try {
    await api.post('/callsigns', { callsign: value })
    ElMessage.success('呼号已配置，现在可以建台站了')
    applyCallsign.value = ''
    await loadCallsigns()
    await app.loadLogbooks()
  } finally {
    applying.value = false
  }
}

async function removeCallsign(row) {
  await ElMessageBox.confirm(`解绑呼号 ${row.callsign}？`, '解绑确认', { type: 'warning' })
  await api.delete(`/callsigns/${row.id}`)
  ElMessage.success('已解绑')
  await loadCallsigns()
}

/** 打开转移弹窗，清空上一次的选择。 */
function openTransfer(row) {
  transferTarget.value = row
  transferUserId.value = null
  transferCandidates.value = []
  transferVisible.value = true
}

/** 复用日志簿成员的用户搜索接口，返回 [{id, username, nickname}]。 */
async function searchTransferUsers(keyword) {
  const kw = (keyword || '').trim()
  if (!kw) return
  transferSearching.value = true
  try {
    transferCandidates.value = await api.get('/logbooks/user-search', { params: { keyword: kw } })
  } finally {
    transferSearching.value = false
  }
}

async function doTransfer() {
  if (!transferUserId.value) {
    ElMessage.warning(t('resources.transferPickUser'))
    return
  }
  const u = transferCandidates.value.find((x) => x.id === transferUserId.value)
  const targetName = u ? `${u.nickname || u.username} (${u.username})` : String(transferUserId.value)
  try {
    await ElMessageBox.confirm(
      t('resources.transferConfirm', { callsign: transferTarget.value?.callsign || '', user: targetName }),
      t('resources.transferConfirmTitle'),
      { type: 'warning' }
    )
  } catch {
    return // 用户取消，保持弹窗打开
  }
  transferring.value = true
  try {
    // 转移呼号所有权：后端级联台站与日志簿成员（旧 OWNER 保留 OPERATOR）
    await api.put(`/callsigns/${transferTarget.value.id}/transfer`, { userId: transferUserId.value })
    ElMessage.success(t('resources.transferSuccess'))
    transferVisible.value = false
    await loadCallsigns()
    await loadStations()
    await app.loadLogbooks()
  } catch (e) {
    // 拦截器已弹过的错误不再重复弹
    if (!e?._notified) ElMessage.error(e?.message || t('resources.transferFailed'))
  } finally {
    transferring.value = false
  }
}
</script>

<style scoped>
.res-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}
.count-hint {
  color: var(--muted);
  font-size: 12.5px;
}
.strong {
  font-weight: 650;
}
.affix-tag {
  margin-left: 6px;
  transform: scale(0.9);
}
.affix-doc {
  margin: 0;
  padding-left: 18px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 2;
}
.affix-preview {
  margin-top: 4px;
}
.cs-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
  align-items: start;
}
.apply-box {
  display: flex;
  gap: 8px;
  margin-top: 14px;
}
.tip {
  font-size: 12px;
  margin: 8px 0 0;
}
.transfer-warn {
  margin-top: 12px;
  font-size: 12px;
}
.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}
@media (max-width: 1000px) {
  .cs-grid,
  .grid-2 {
    grid-template-columns: 1fr;
  }
}

.res-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
  overflow-x: auto;
}
@media (max-width: 768px) {
  .res-pager {
    justify-content: center;
  }
  .res-pager .el-pagination__sizes {
    display: none;
  }
}
</style>
