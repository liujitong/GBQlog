<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.qso') }}</h2>
        <p class="page-sub">{{ logbook ? logbook.name : '请先创建日志簿' }}</p>
      </div>
      <div class="toolbar">
        <el-button :icon="Upload" @click="importVisible = true" :disabled="!canWrite">导入 ADIF</el-button>
        <el-button :icon="Download" @click="exportAdif">导出 ADIF</el-button>
        <el-button :icon="Document" @click="exportCsv">导出 CSV</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate" :disabled="!canWrite">新增 QSO</el-button>
      </div>
    </div>

    <div class="panel panel-pad filter-panel">
      <button type="button" class="mobile-filter-toggle" @click="filtersOpen = !filtersOpen">
        <span>筛选条件<em v-if="activeFilterCount">{{ activeFilterCount }}</em></span>
        <el-icon :class="{ open: filtersOpen }"><ArrowDown /></el-icon>
      </button>
      <div class="filter-body" :class="{ open: filtersOpen }">
      <div class="toolbar">
        <el-input v-model="filters.callsign" placeholder="对方呼号" clearable style="width: 150px" @keyup.enter="search" />
        <el-select v-model="filters.band" placeholder="波段" clearable style="width: 120px">
          <el-option v-for="b in app.bands" :key="b.name" :label="b.name" :value="b.name" />
        </el-select>
        <el-select v-model="filters.mode" placeholder="模式" clearable style="width: 130px">
          <el-option v-for="m in app.modes" :key="m.name" :label="m.name" :value="m.name" />
        </el-select>
        <el-date-picker v-model="filters.dateRange" type="daterange" value-format="YYYY-MM-DD"
                        start-placeholder="开始日期" end-placeholder="结束日期" style="width: 250px" />
        <el-select v-model="filters.qslSent" placeholder="QSL 发" clearable style="width: 110px">
          <el-option label="已发" value="Y" /><el-option label="未发" value="N" />
        </el-select>
        <el-select v-model="filters.qslRcvd" placeholder="QSL 收" clearable style="width: 110px">
          <el-option label="已收" value="Y" /><el-option label="未收" value="N" />
        </el-select>
        <el-input v-model="filters.keyword" placeholder="网格 / QTH / 备注" clearable style="width: 180px" @keyup.enter="search" />
        <el-button type="primary" :icon="Search" @click="search">查询</el-button>
        <el-button :icon="Refresh" @click="reset">重置</el-button>
      </div>
      </div>
    </div>

    <div class="panel table-panel">
      <el-table class="qso-desktop-table" :data="rows" v-loading="loading" style="width: 100%"
                @row-dblclick="openEdit">
        <el-table-column label="时间 (本地)" width="160">
          <template #default="{ row }">{{ utcToLocal(row.qsoTimeUtc) }}</template>
        </el-table-column>
        <el-table-column label="呼号" width="125">
          <template #default="{ row }"><span class="mono call">{{ row.callsign }}</span></template>
        </el-table-column>
        <el-table-column label="波段" width="86">
          <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.band || '—' }}</el-tag></template>
        </el-table-column>
          <el-table-column prop="mode" label="模式" width="92" />
          <el-table-column label="频率" width="150">
          <template #default="{ row }">
            <span class="mono">{{ row.freqMhz ? row.freqMhz + ' MHz' : '—' }}</span>
            <span v-if="row.satName" class="muted sat-via"> via {{ row.satName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="RST" width="118">
          <template #default="{ row }"><span class="mono">{{ row.rstSent || '—' }} / {{ row.rstRecv || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="台站" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.stationName || row.stationCallsign || '—' }}
          </template>
        </el-table-column>
        <el-table-column label="DXCC" width="132" show-overflow-tooltip>
          <template #default="{ row }">
            <CountryTag :item="row" />
            <!-- 地区紧跟 DXCC：中国省份 / 日本呼号区；为空时回落 ADIF STATE（如美国州） -->
            <span v-if="subdivisionText(row)" class="muted"> · {{ subdivisionText(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="QTH" min-width="160">
          <template #default="{ row }">
            <span class="mono qth-text">{{ qthText(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="QSL" width="92">
          <template #default="{ row }">
            <el-tag size="small" :type="row.qslSent === 'Y' ? 'success' : 'info'" effect="plain">发</el-tag>
            <el-tag size="small" :type="row.qslRcvd === 'Y' ? 'success' : 'info'" effect="plain">收</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="LoTW" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="row.lotwSent === 'Y' ? 'success' : 'info'" effect="plain">传</el-tag>
            <el-tag size="small" :type="row.lotwRcvd === 'Y' ? 'success' : 'info'" effect="plain">确</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="operatorName" label="操作员" width="100" show-overflow-tooltip />
        <el-table-column label="操作" width="122" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-tooltip content="编辑" placement="top">
                <el-button circle size="small" :icon="Edit" @click="openEdit(row)" />
              </el-tooltip>
              <el-tooltip content="二维码" placement="top">
                <el-button circle size="small" :icon="Picture" @click="showQr(row)" />
              </el-tooltip>
              <el-tooltip content="删除" placement="top">
                <el-button circle size="small" type="danger" plain :icon="Delete" @click="remove(row)" />
              </el-tooltip>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="mobile-qso-list" v-loading="loading">
        <article v-for="row in rows" :key="row.id" class="mobile-qso-card">
          <header>
            <b class="mono">{{ row.callsign }}</b>
            <span class="muted">{{ utcToLocal(row.qsoTimeUtc) }}</span>
          </header>
          <div class="mobile-qso-meta">
            <el-tag size="small" effect="plain">{{ row.band || '—' }}</el-tag>
            <span>{{ row.mode || '—' }}</span>
            <span class="mono">{{ row.freqMhz ? row.freqMhz + ' MHz' : '—' }}</span>
            <span v-if="row.stationName || row.stationCallsign" class="muted">
              {{ row.stationName || row.stationCallsign }}
            </span>
          </div>
          <div class="mobile-qso-qth mono">{{ qthText(row) }}</div>
          <div class="mobile-qso-tags">
            <el-tag size="small" :type="row.qslSent === 'Y' ? 'success' : 'info'" effect="plain">
              卡{{ row.qslSent === 'Y' ? '已发' : '未发' }}
            </el-tag>
            <el-tag size="small" :type="row.qslRcvd === 'Y' ? 'success' : 'info'" effect="plain">
              卡{{ row.qslRcvd === 'Y' ? '已收' : '未收' }}
            </el-tag>
            <el-tag size="small" :type="row.lotwRcvd === 'Y' ? 'success' : 'info'" effect="plain">
              LoTW {{ row.lotwRcvd === 'Y' ? '已确认' : '未确认' }}
            </el-tag>
          </div>
          <footer>
            <el-button size="small" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" @click="showQr(row)">确认码</el-button>
            <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
          </footer>
        </article>
        <el-empty v-if="!rows.length && !loading" description="暂无通联记录" />
      </div>

      <div class="pager">
        <el-pagination v-model:current-page="page" v-model:page-size="size" :total="total"
                       layout="total, sizes, prev, pager, next" :page-sizes="[20, 50, 100]"
                       @current-change="load" @size-change="search" />
      </div>
    </div>

    <!-- QSO 编辑抽屉 -->
    <el-drawer v-model="editorVisible" :title="form.id ? '编辑 QSO' : '新增 QSO'" size="720px" destroy-on-close>
      <!-- 地区由呼号派生，只展示不可编辑，也不进保存 payload -->
      <div class="subdivision-line">
        <span class="muted">{{ t('qso.subdivision') }}</span>
        <b>{{ subdivisionText(detail) || '—' }}</b>
      </div>
      <div class="subdivision-line">
        <span class="muted">CQ / ITU 区</span>
        <b>{{ detail.cqz ?? '—' }} / {{ detail.ituz ?? '—' }}</b>
      </div>
      <div v-if="form.id" class="subdivision-line">
        <span class="muted">状态</span>
        <span>
          <el-tag size="small" :type="form.lotwSent === 'Y' ? 'success' : 'info'" effect="plain">
            LoTW {{ form.lotwSent === 'Y' ? '已上传' : '未上传' }}
          </el-tag>
          <el-tag size="small" :type="detail.lotwRcvd === 'Y' ? 'success' : 'info'" effect="plain">
            LoTW {{ detail.lotwRcvd === 'Y' ? '已确认' : '未确认' }}
          </el-tag>
          <el-tag size="small" :type="detail.qslRcvd === 'Y' ? 'success' : 'info'" effect="plain">
            卡片{{ detail.qslRcvd === 'Y' ? '已收' : '未收' }}
          </el-tag>
        </span>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="qso-form">
        <div class="section-title">基本信息</div>
        <div class="grid-3">
          <el-form-item label="对方呼号" prop="callsign" required>
            <el-input v-model="form.callsign" class="mono" placeholder="BG5IOW" @blur="upperCallsign" />
          </el-form-item>
          <el-form-item label="通联时间（本地）" prop="qsoTime" required>
            <el-date-picker v-model="form.qsoTime" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss"
                            style="width: 100%" :clearable="false" />
          </el-form-item>
          <el-form-item label="模式" prop="mode" required>
            <el-select v-model="form.mode" filterable allow-create default-first-option style="width: 100%">
              <el-option v-for="m in app.modes" :key="m.name" :label="m.name" :value="m.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="台站（本台）" prop="stationId">
            <el-input v-if="archivedStation" :model-value="stationLabel(archivedStation)" readonly
                      class="archived-field" @click="warnArchived('台站')" />
            <el-select v-else v-model="form.stationId" filterable clearable style="width: 100%"
                       placeholder="本次使用的台站">
              <el-option v-for="s in formStations" :key="s.id"
                         :label="`${stationLabel(s)}${s.archived ? '（已折叠）' : ''}`" :value="s.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="频率 (MHz)" prop="freqMhz" required>
            <el-input v-model="form.freqMhz" placeholder="14.074" @blur="syncBand" />
          </el-form-item>
          <el-form-item label="波段" prop="band" required>
            <el-select v-model="form.band" filterable allow-create clearable style="width: 100%">
              <el-option v-for="b in app.bands" :key="b.name" :label="b.name" :value="b.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="传播模式">
            <el-select v-model="form.propMode" filterable allow-create clearable style="width: 100%"
                       placeholder="如 SAT / EME">
              <el-option v-for="p in ['SAT','EME','ES','MS','AU','TEP','F2','TROP']" :key="p" :label="p" :value="p" />
            </el-select>
          </el-form-item>
          <el-form-item label="卫星">
            <el-select v-model="form.satName" filterable allow-create clearable style="width: 100%"
                       placeholder="如 SO-50 / ARISS" @change="onSatChange">
              <el-option v-for="s in satellites" :key="s.name" :label="s.name" :value="s.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="功率 (W)" prop="txPower" required>
            <el-input v-model="form.txPower" placeholder="100" />
          </el-form-item>
          <el-form-item label="我方 RST" prop="rstSent" required>
            <el-input v-model="form.rstSent" placeholder="59" />
          </el-form-item>
          <el-form-item label="对方 RST" prop="rstRecv" required>
            <el-input v-model="form.rstRecv" placeholder="59" />
          </el-form-item>
          <el-form-item label="设备" prop="deviceId" required>
            <el-input v-if="archivedDevice" :model-value="deviceLabel(archivedDevice)" readonly
                      class="archived-field" @click="warnArchived('设备')" />
            <el-select v-else v-model="form.deviceId" clearable style="width: 100%" placeholder="请选择">
              <el-option v-for="d in formDevices" :key="d.id"
                         :label="`${deviceLabel(d)}${d.archived ? '（已折叠）' : ''}`" :value="d.id" />
            </el-select>
            <div v-if="!devices.length" class="muted tip">
              还没有可用设备，请先到「资源管理 → 设备」添加，新增通联时才能选到。
            </div>
          </el-form-item>
        </div>

        <div class="section-title">对方信息</div>
        <div class="grid-3">
          <el-form-item label="网格 / 坐标" style="grid-column: 1 / -1">
            <GridCoordInput v-model:grid="form.grid" v-model:lat="form.lat" v-model:lon="form.lon"
                            :show-locate="false" />
          </el-form-item>
          <el-form-item label="QTH"><el-input v-model="form.qth" /></el-form-item>
          <el-form-item label="姓名"><el-input v-model="form.name" /></el-form-item>
          <el-form-item label="IOTA"><el-input v-model="form.iota" /></el-form-item>
          <el-form-item label="SOTA"><el-input v-model="form.sotaRef" /></el-form-item>
          <el-form-item label="POTA"><el-input v-model="form.potaRef" /></el-form-item>
        </div>

        <div class="section-title">QSL / 上传状态</div>
        <div class="grid-4">
          <el-form-item label="卡片已发">
            <el-select v-model="form.qslSent" style="width: 100%">
              <el-option label="未发" value="N" /><el-option label="已发" value="Y" />
            </el-select>
          </el-form-item>
          <el-form-item label="卡片已收">
            <el-select v-model="form.qslRcvd" style="width: 100%">
              <el-option label="未收" value="N" /><el-option label="已收" value="Y" />
            </el-select>
          </el-form-item>
          <el-form-item label="LoTW">
            <el-select v-model="form.lotwSent" style="width: 100%">
              <el-option label="未传" value="N" /><el-option label="已传" value="Y" />
            </el-select>
          </el-form-item>
          <el-form-item label="eQSL">
            <el-select v-model="form.eqslSent" style="width: 100%">
              <el-option label="未传" value="N" /><el-option label="已传" value="Y" />
            </el-select>
          </el-form-item>
        </div>

        <div class="section-title">扩展信息</div>
        <div class="grid-3">
          <el-form-item label="副模式">
            <el-input v-model="form.submode" placeholder="如 FT8 / SSTV" />
          </el-form-item>
          <el-form-item label="接收频率 (MHz)">
            <el-input v-model="form.freqRxMhz" placeholder="跨频段 / 卫星下行" />
          </el-form-item>
          <el-form-item label="接收功率 (W)">
            <el-input v-model="form.rxPower" placeholder="可选" />
          </el-form-item>
          <el-form-item label="州 / 省">
            <el-input v-model="form.state" placeholder="ADIF STATE" />
          </el-form-item>
          <el-form-item label="县 / 区">
            <el-input v-model="form.cnty" placeholder="ADIF CNTY" />
          </el-form-item>
          <el-form-item label="WWFF">
            <el-input v-model="form.wwffRef" placeholder="WWFF_REF" />
          </el-form-item>
          <el-form-item label="竞赛 ID">
            <el-input v-model="form.contestId" placeholder="CONTEST_ID" />
          </el-form-item>
          <el-form-item label="SRX / STX">
            <div style="display:flex; gap:8px; width:100%">
              <el-input v-model="form.srx" placeholder="SRX" />
              <el-input v-model="form.stx" placeholder="STX" />
            </div>
          </el-form-item>
          <el-form-item label="对方邮箱">
            <el-input v-model="form.email" placeholder="可选" />
          </el-form-item>
          <el-form-item label="卫星模式">
            <el-input v-model="form.satMode" placeholder="SAT_MODE" />
          </el-form-item>
          <el-form-item label="QSL Via">
            <el-select v-model="form.qslVia" clearable style="width:100%">
              <el-option label="卡片局 (B)" value="B" />
              <el-option label="直邮 (D)" value="D" />
              <el-option label="电子 (E)" value="E" />
              <el-option label="管理员 (M)" value="M" />
            </el-select>
          </el-form-item>
        </div>
        <div class="grid-4">
          <el-form-item label="发卡方式">
            <el-select v-model="form.qslSentVia" clearable style="width:100%">
              <el-option label="卡片局" value="B" /><el-option label="直邮" value="D" />
              <el-option label="电子" value="E" /><el-option label="管理员" value="M" />
            </el-select>
          </el-form-item>
          <el-form-item label="收卡方式">
            <el-select v-model="form.qslRcvdVia" clearable style="width:100%">
              <el-option label="卡片局" value="B" /><el-option label="直邮" value="D" />
              <el-option label="电子" value="E" /><el-option label="管理员" value="M" />
            </el-select>
          </el-form-item>
          <el-form-item label="LoTW 确认">
            <el-select v-model="form.lotwRcvd" style="width:100%">
              <el-option label="未确认" value="N" /><el-option label="已确认" value="Y" />
            </el-select>
          </el-form-item>
          <el-form-item label="eQSL 确认">
            <el-select v-model="form.eqslRcvd" style="width:100%">
              <el-option label="未确认" value="N" /><el-option label="已确认" value="Y" />
            </el-select>
          </el-form-item>
        </div>

        <template v-if="form.id">
          <div class="section-title">系统记录（只读）</div>
          <div class="readonly-grid">
            <div><span>我的网格</span><b>{{ detail.myGrid || '—' }}</b></div>
            <div><span>我的坐标</span><b>{{ myCoordText }}</b></div>
            <div><span>确认来源</span><b>{{ detail.confirmSource || '—' }}</b></div>
            <div><span>确认时间</span><b>{{ detail.confirmedAt ? utcToLocal(detail.confirmedAt) : '—' }}</b></div>
            <div><span>确认备注</span><b>{{ detail.confirmNote || '—' }}</b></div>
            <div><span>卡片签收时间</span><b>{{ detail.signedAt ? utcToLocal(detail.signedAt) : '—' }}</b></div>
            <div><span>发卡日期</span><b>{{ detail.qslSentDate || '—' }}</b></div>
            <div><span>收卡日期</span><b>{{ detail.qslRcvdDate || '—' }}</b></div>
            <div><span>卡片需求</span><b>{{ detail.cardNeed || '—' }}</b></div>
            <div><span>最近 LoTW 上传</span><b>{{ detail.lotwSentAt ? utcToLocal(detail.lotwSentAt) : '—' }}</b></div>
            <div><span>呼号前缀</span><b>{{ detail.pfx || '—' }}</b></div>
            <div><span>通联距离</span><b>{{ detail.distanceKm != null ? Math.round(detail.distanceKm).toLocaleString() + ' km' : '—' }}</b></div>
          </div>
        </template>

        <div class="section-title">备注</div>
        <div class="grid-2">
          <el-form-item label="本台天馈">
            <el-input v-model="form.antenna" placeholder="我方使用（ADIF MY_ANTENNA）" />
          </el-form-item>
          <el-form-item label="对方天馈">
            <el-input v-model="form.peerAntenna" placeholder="对方使用（ADIF ANTENNA）" maxlength="64" />
          </el-form-item>
        </div>
        <div class="grid-2">
          <el-form-item label="电台"><el-input v-model="form.rig" /></el-form-item>
          <el-form-item label="确认来源">
            <el-select v-model="form.confirmSource" clearable placeholder="未确认">
              <el-option label="对方自助确认" value="PUBLIC_LINK" />
              <el-option label="本机手动标记" value="MANUAL" />
              <el-option label="ADIF 导入" value="IMPORT" />
              <el-option label="LoTW" value="LOTW" />
              <el-option label="eQSL" value="EQSL" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="详细笔记"><el-input v-model="form.notes" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <div class="drawer-foot">
        <el-button @click="editorVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
    </el-drawer>

    <!-- ADIF 导入 -->
    <el-dialog v-model="importVisible" title="导入 ADIF" width="640px" destroy-on-close>
      <el-upload drag :auto-upload="false" :limit="1" accept=".adi,.adif,.txt"
                 :on-change="onFileChange" :on-remove="() => (importFile = null)">
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽 ADIF 文件到此处，或 <em>点击选择</em></div>
        <template #tip>
          <div class="el-upload__tip">
            ADIF：.adi / .adif / .txt（UTF-8），仅支持 ADIF 导入
          </div>
        </template>
      </el-upload>
      <el-divider>或粘贴 ADIF 内容</el-divider>
      <el-input v-model="importText" type="textarea" :rows="6" placeholder="<call:5>BG5IOW <band:3>40m ..."
                />
      <el-divider>导入时统一套用（可选）</el-divider>
      <p class="muted import-tip">
        选择台站、设备、呼号等默认值；文件中的值优先。
      </p>
      <div class="grid-2">
        <el-form-item label="台站地址">
          <el-select v-model="importStationId" clearable filterable placeholder="默认使用日志簿的台站"
                     style="width: 100%">
            <el-option v-for="s in importStations" :key="s.id"
                       :label="`${s.name}${s.callsign ? ' · ' + s.callsign : ''}`" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="设备">
          <el-select v-model="importDeviceId" clearable filterable placeholder="不指定" style="width: 100%">
            <el-option v-for="d in importDevices" :key="d.id" :label="`${d.dno} · ${d.name}`" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="本台呼号">
          <el-input v-model="importStationCallsign" class="mono" placeholder="留空则用台站上的呼号" />
        </el-form-item>
        <el-form-item label="操作呼号">
          <el-input v-model="importOperatorCallsign" class="mono" placeholder="留空则用本台呼号" />
        </el-form-item>
        <el-form-item label="天线">
          <el-input v-model="importAntenna" placeholder="例如：DP 20m" />
        </el-form-item>
        <el-form-item label="功率 (W)">
          <!-- 数字输入框：以前是普通文本框，填「100W」也能提交，后端 BigDecimal 转换失败只会报
               「服务器内部错误」，用户根本看不出是自己多打了一个 W。 -->
          <el-input-number v-model="importTxPower" :min="0" :max="100000" :precision="2"
                           :controls="false" placeholder="只填数字，例如 100" style="width: 100%" />
        </el-form-item>
      </div>
      <div class="import-options">
        <el-switch v-model="skipDuplicates" active-text="跳过 1 分钟内重复记录" />
      </div>
      <div v-if="importResult" class="import-result">
        <el-alert :title="importResult.messages?.[0]" :type="importResult.failed ? 'warning' : 'success'" :closable="false" />
        <div class="import-stats">
          <span>成功 <b>{{ importResult.imported }}</b></span>
          <span>重复 <b>{{ importResult.duplicated }}</b></span>
          <span>失败 <b>{{ importResult.failed }}</b></span>
        </div>
      </div>
      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
        <el-button type="primary" :loading="importing" @click="doImport">开始导入</el-button>
      </template>
    </el-dialog>

    <!-- 导出 ADIF：按字段分类/预设选择导出内容 -->
    <el-dialog v-model="exportVisible" title="导出 ADIF" width="min(720px, 94vw)" destroy-on-close>
      <div v-if="adifCatalogLoading" class="muted adif-loading">正在加载字段目录…</div>
      <template v-else-if="adifCatalog">
        <p class="muted adif-tip">
          可按预设或自定义勾选导出字段；<b>CALL / QSO_DATE / TIME_ON</b> 为通联核心标识，始终包含。
        </p>
        <div class="adif-presets">
          <span class="adif-label">导出预设</span>
          <el-radio-group v-model="adifPreset" size="small" @change="applyAdifPreset">
            <el-radio-button v-for="p in adifCatalog.presets || []" :key="p.key" :value="p.key">
              {{ p.label }}
            </el-radio-button>
          </el-radio-group>
          <span v-if="adifPreset === 'custom'" class="adif-custom-tag">自定义</span>
        </div>
        <p class="muted adif-preset-desc">{{ adifPresetDesc }}</p>
        <div class="adif-field-groups">
          <div v-for="g in adifCatalog.groups || []" :key="g.key" class="adif-group">
            <div class="adif-group-head">
              <el-checkbox :model-value="groupAllChecked(g)" :indeterminate="groupIndeterminate(g)"
                           @change="toggleAdifGroup(g, $event)">{{ g.label }}</el-checkbox>
              <span class="muted">{{ groupSelectedCount(g) }} / {{ g.fields.length }}</span>
            </div>
            <div class="adif-field-grid">
              <el-checkbox v-for="f in g.fields" :key="f.tag" :model-value="adifSelected.includes(f.tag)"
                           :disabled="f.required" @change="toggleAdifField(f.tag, $event)">
                <span class="adif-field-label">{{ f.label }}</span>
                <span class="adif-tag mono">{{ f.tag }}</span>
                <span v-if="f.required" class="adif-req">必选</span>
              </el-checkbox>
            </div>
          </div>
        </div>
      </template>
      <template #footer>
        <span class="adif-selected-count muted">
          已选 <b>{{ adifSelected.length }}</b> / {{ adifCatalog?.allFields?.length || 0 }} 个字段
        </span>
        <el-button @click="exportVisible = false">取消</el-button>
        <el-button type="primary" :icon="Download" :loading="exportingAdif"
                   :disabled="!adifCatalog || adifCatalogLoading" @click="doExportAdif">导出 .adi</el-button>
      </template>
    </el-dialog>

    <!-- 通联确认二维码 -->
    <el-dialog v-model="qrVisible" title="通联确认链接" width="480px" destroy-on-close>
      <div class="print-area qr-box">
        <img v-if="qrImage" :src="qrImage" alt="QSO QR" class="qr-img" />
        <p class="qr-call mono">{{ qrRow?.stationCallsign }} ⇄ {{ qrRow?.callsign }}</p>
        <p class="qr-meta muted">
          {{ qrRow ? utcToLocal(qrRow.qsoTimeUtc) : '' }} · {{ qrRow?.band || '—' }} · {{ qrRow?.mode || '—' }}
        </p>
        <p class="qr-url mono">{{ qrUrl }}</p>
      </div>
      <el-form label-width="92px" class="qr-mail-form" @submit.prevent>
        <el-form-item label="对方邮箱">
          <el-input v-model="qrMail.email" class="mono" placeholder="om@example.com" />
        </el-form-item>
        <el-form-item label="邮件语言">
          <el-select v-model="qrLang" style="width: 180px">
            <el-option label="中文" value="zh" />
            <el-option label="English" value="en" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :loading="qrMailing" @click="sendQrLink('confirm')">发确认链接</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="copyQrLink">复制确认链接</el-button>
        <el-button @click="printQr">打印</el-button>
        <el-button type="primary" @click="qrVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Upload, Download, Search, Refresh, UploadFilled, Document, Edit, Picture, Delete } from '@element-plus/icons-vue'
import QRCode from 'qrcode'
import api, { downloadFile } from '@/api'
import { useAppStore } from '@/store/app'
import { localToUtc, utcToLocal, nowLocalInput } from '@/utils/format'
import { countryName } from '@/utils/dxcc'
import CountryTag from '@/components/CountryTag.vue'
import GridCoordInput from '@/components/GridCoordInput.vue'

const { t, locale } = useI18n()
const app = useAppStore()
const route = useRoute()

const logbook = computed(() => app.currentLogbook)
const canWrite = computed(() => app.canWrite)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const devices = ref([])
// 一个执照呼号一本簿，簿下多个台站（QTH/操作呼号）：新增 QSO 要选这次用哪一台
const stations = ref([])
const filters = reactive({ callsign: '', band: '', mode: '', dateRange: [], qslSent: '', qslRcvd: '', keyword: '' })
/** 手机端默认收起筛选面板，让首屏直接看到通联卡片；桌面端始终展开 */
const filtersOpen = ref(false)
const activeFilterCount = computed(() => {
  let n = 0
  if ((filters.callsign || '').trim()) n++
  if (filters.band) n++
  if (filters.mode) n++
  if (Array.isArray(filters.dateRange) && filters.dateRange.length === 2) n++
  if (filters.qslSent) n++
  if (filters.qslRcvd) n++
  if ((filters.keyword || '').trim()) n++
  return n
})

const editorVisible = ref(false)
/** 当前编辑 QSO 的只读展示字段（目前只有派生的「地区」），不参与提交 */
const detail = ref({})
const myCoordText = computed(() => {
  const lat = detail.value?.myLat
  const lon = detail.value?.myLon
  if (lat === null || lat === undefined || lon === null || lon === undefined) return '—'
  return `${Number(lat).toFixed(4)}, ${Number(lon).toFixed(4)}`
})
const saving = ref(false)
const formRef = ref(null)
const formStations = computed(() => stations.value.filter((s) => (!logbook.value
  || !s.baseCallsign || s.baseCallsign === logbook.value.callsign
  || s.callsign === logbook.value.callsign)
  && (!s.archived || (form.id && s.id === form.stationId))))
const formDevices = computed(() => devices.value.filter((d) =>
  !d.archived || (form.id && d.id === form.deviceId)))
const archivedStation = computed(() => stations.value.find((s) =>
  s.id === form.stationId && s.archived) || null)
const archivedDevice = computed(() => devices.value.find((d) =>
  d.id === form.deviceId && d.archived) || null)
function stationLabel(s) {
  return s ? `${s.name}${s.callsign ? ' · ' + s.callsign : ''}` : '—'
}
function deviceLabel(d) {
  return d ? `${d.dno || ''} ${d.name || ''}`.trim() : '—'
}
function qthText(row) {
  const grid = row?.grid || null
  const dist = row?.distanceKm != null ? `${Math.round(row.distanceKm).toLocaleString('zh-CN')} km` : null
  if (!grid && !dist) return '—'
  return `${grid || '—'} · ${dist || '—'}`
}
function warnArchived(kind) {
  ElMessage.warning(`该${kind}已被折叠，请前往台站与资源页面解除折叠再试`)
}
const form = reactive(blankForm())
const satellites = ref([])
const importVisible = ref(false)
const importing = ref(false)
const importFile = ref(null)
const importText = ref('')
const importResult = ref(null)
// 导入时统一套用的默认值：台站地址、设备、本台/操作呼号、天线、功率
const importStations = ref([])
const importDevices = ref([])
const importStationId = ref(null)
const importDeviceId = ref(null)
const importStationCallsign = ref('')
const importOperatorCallsign = ref('')
const importAntenna = ref('')
const importTxPower = ref(null)

watch(importVisible, async (open) => {
  if (!open) return
  if (importStations.value.length === 0) {
    try {
      importStations.value = await api.get('/stations')
    } catch { /* 列表拿不到也能导入，只是没有可选项 */ }
  }
  if (importDevices.value.length === 0) {
    try {
      importDevices.value = await api.get('/devices')
    } catch { /* 同上 */ }
  }
})
const skipDuplicates = ref(true)
const qrVisible = ref(false)
const qrImage = ref('')
const qrUrl = ref('')
const qrRow = ref(null)
const qrMail = reactive({ email: '' })
const qrMailing = ref(false)
const qrLang = ref('zh')

function onSatChange(v) {
  if (v) form.propMode = form.propMode || 'SAT'
}

function blankForm() {
  return {
    id: null, stationId: null, callsign: '', qsoTime: nowLocalInput(), mode: 'SSB', band: '', freqMhz: '',
    submode: '', freqRxMhz: '', rxPower: '', state: '', cnty: '', wwffRef: '',
    contestId: '', srx: '', stx: '', email: '', qslVia: '', qslSentVia: '', qslRcvdVia: '',
    lotwRcvd: 'N', eqslRcvd: 'N',
    rstSent: '59', rstRecv: '59', txPower: '', grid: '', qth: '', name: '', iota: '', sotaRef: '',
    potaRef: '', lat: '', lon: '', propMode: '', satName: '', satMode: '',
    qslSent: 'N', qslRcvd: 'N', lotwSent: 'N', eqslSent: 'N', deviceId: null,
    rig: '', antenna: '', peerAntenna: '', confirmSource: '', remark: '', notes: ''
  }
}

/** 数字型必填项：空值、非数字、越界分别给不同提示，避免只弹一句"不能为空"。 */
function numberRule(label, min, max) {
  return (rule, value, callback) => {
    if (value === '' || value === null || value === undefined) {
      callback(new Error(`请填写${label}`))
      return
    }
    const n = Number(value)
    if (!Number.isFinite(n)) {
      callback(new Error(`${label}必须是数字`))
      return
    }
    if (n <= min || n > max) {
      callback(new Error(`${label}应在 ${min}~${max} 之间`))
      return
    }
    callback()
  }
}

/**
 * 新增/编辑 QSO 的必填校验。
 *
 * 这些都是判定一次通联是否成立的最小信息：没有频率/波段就统计不了，
 * 没有 RST 就无法交换报告，没有功率和设备则事后查不了是哪套设备打的。
 */
const rules = {
  callsign: [{ required: true, message: '请填写对方呼号', trigger: 'blur' }],
  qsoTime: [{ required: true, message: '请选择通联时间', trigger: 'change' }],
  mode: [{ required: true, message: '请选择模式', trigger: 'change' }],
  freqMhz: [{ validator: numberRule('频率', 0, 100000), trigger: 'blur' }],
  band: [{ required: true, message: '请选择波段', trigger: 'change' }],
  stationId: [{ required: true, message: '请选择台站', trigger: 'change' }],
  txPower: [{ validator: numberRule('功率', 0, 100000), trigger: 'blur' }],
  rstSent: [{ required: true, message: '请填写我方 RST', trigger: 'blur' }],
  rstRecv: [{ required: true, message: '请填写对方 RST', trigger: 'blur' }],
  deviceId: [
    {
      validator: (rule, value, callback) => {
        if (!devices.value.length) {
          callback(new Error('还没有可选设备，请先到「资源管理 → 设备」添加'))
          return
        }
        if (value === null || value === undefined || value === '') {
          callback(new Error('请选择设备'))
          return
        }
        callback()
      },
      trigger: 'change'
    }
  ]
}

async function loadStations() {
  try {
    stations.value = await api.get('/stations', { params: { includeArchived: true } })
  } catch {
    /* 台站列表拿不到时后端会按呼号取第一个台站，不阻断记录 */
  }
}

onMounted(async () => {
  api.get('/meta/satellites').then((d) => { satellites.value = Array.isArray(d) ? d : [] }).catch(() => {})
  await app.loadMeta()
  if (!app.logbooks.length) await app.loadLogbooks()
  await loadDevices()
  await loadStations()
  await load()
  if (route.query.new === '1') openCreate()
  if (route.query.import === '1') importVisible.value = true
})

watch(() => app.currentLogbook?.id, () => {
  page.value = 1
  load()
})

async function load() {
  if (!logbook.value) return
  loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filters.callsign) params.callsign = filters.callsign
    if (filters.band) params.band = filters.band
    if (filters.mode) params.mode = filters.mode
    if (filters.qslSent) params.qslSent = filters.qslSent
    if (filters.qslRcvd) params.qslRcvd = filters.qslRcvd
    if (filters.keyword) params.keyword = filters.keyword
    if (filters.dateRange?.length === 2) {
      params.start = localToUtc(`${filters.dateRange[0]}T00:00:00`)
      params.end = localToUtc(`${filters.dateRange[1]}T23:59:59`)
    }
    const data = await api.get(`/logbooks/${logbook.value.id}/qso`, { params })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function loadDevices() {
  try {
    devices.value = await api.get('/devices', { params: { includeArchived: true } })
  } catch (e) {
    devices.value = []
  }
}

function search() {
  page.value = 1
  load()
}

function reset() {
  Object.assign(filters, { callsign: '', band: '', mode: '', dateRange: [], qslSent: '', qslRcvd: '', keyword: '' })
  search()
}

function openCreate() {
  Object.assign(form, blankForm())
  form.stationId = formStations.value[0]?.id ?? null
  detail.value = {}
  editorVisible.value = true
}

/**
 * 地区展示值：中文界面用 subdivision，英文界面用 subdivisionEn。
 * 派生字段可能为空（港澳台、未覆盖实体），此时回落 ADIF 的 state（如美国州），
 * 两者都没有就返回空串，调用方决定显示「—」还是不显示。
 */
function subdivisionText(row) {
  if (!row) return ''
  const value = locale.value === 'en' ? row.subdivisionEn : row.subdivision
  if (value) return value
  // 港澳台的实体名本身就是地区（subdivision 为空），此时 state 与 country 同值，
  // 直接回落会渲染成「中国香港 · 中国香港」，所以同值不显示。
  const state = row.state || ''
  return state && state !== row.country ? state : ''
}

async function openEdit(row) {
  const data = await api.get(`/qso/${row.id}`)
  // 字段要全量回填：漏掉 deviceId 这类字段的话，保存时会把原有值清空
  Object.assign(form, {
    ...blankForm(),
    id: data.id,
    stationId: data.stationId ?? null,
    callsign: data.callsign,
    qsoTime: utcToLocal(data.qsoTimeUtc, 'YYYY-MM-DDTHH:mm:ss'),
    mode: data.mode,
    band: data.band || '',
    freqMhz: data.freqMhz ?? '',
    submode: data.submode || '',
    freqRxMhz: data.freqRxMhz ?? '',
    rxPower: data.rxPower ?? '',
    state: data.state || '',
    cnty: data.cnty || '',
    wwffRef: data.wwffRef || '',
    contestId: data.contestId || '',
    srx: data.srx || '',
    stx: data.stx || '',
    email: data.email || '',
    qslVia: data.qslVia || '',
    qslSentVia: data.qslSentVia || '',
    qslRcvdVia: data.qslRcvdVia || '',
    lotwRcvd: data.lotwRcvd || 'N',
    eqslRcvd: data.eqslRcvd || 'N',
    rstSent: data.rstSent || '',
    rstRecv: data.rstRecv || '',
    txPower: data.txPower ?? '',
    grid: data.grid || '',
    lat: data.lat ?? '',
    lon: data.lon ?? '',
    qth: data.qth || '',
    name: data.name || '',
    iota: data.iota || '',
    sotaRef: data.sotaRef || '',
    potaRef: data.potaRef || '',
    propMode: data.propMode || '',
    satName: data.satName || '',
    satMode: data.satMode || '',
    qslSent: data.qslSent || 'N',
    qslRcvd: data.qslRcvd || 'N',
    lotwSent: data.lotwSent || 'N',
    eqslSent: data.eqslSent || 'N',
    deviceId: data.deviceId ?? null,
    rig: data.rig || '',
    antenna: data.antenna || '',
    peerAntenna: data.peerAntenna || '',
    confirmSource: data.confirmSource || '',
    remark: data.remark || '',
    notes: data.notes || ''
  })
  detail.value = data
  editorVisible.value = true
}

function upperCallsign() {
  form.callsign = (form.callsign || '').trim().toUpperCase()
}

function syncBand() {
  const freq = parseFloat(form.freqMhz)
  if (!freq || form.band) return
  const band = app.bands.find((b) => freq >= Number(b.startMhz) && freq <= Number(b.endMhz))
  if (band) form.band = band.name
}

async function save() {
  if (!logbook.value) return
  if (formRef.value) {
    try {
      await formRef.value.validate()
    } catch (e) {
      ElMessage.warning('请先补全标红的必填项')
      return
    }
  }
  saving.value = true
  try {
    const payload = {
      logbookId: logbook.value.id,
      stationId: form.stationId,
      callsign: form.callsign.trim().toUpperCase(),
      mode: form.mode,
      qsoTimeUtc: localToUtc(form.qsoTime),
      band: form.band || null,
      freqMhz: form.freqMhz ? Number(form.freqMhz) : null,
      rstSent: form.rstSent || null,
      rstRecv: form.rstRecv || null,
      txPower: form.txPower ? Number(form.txPower) : null,
      rxPower: form.rxPower === '' ? null : Number(form.rxPower),
      freqRxMhz: form.freqRxMhz === '' ? null : Number(form.freqRxMhz),
      submode: form.submode || null,
      lat: form.lat === '' ? null : Number(form.lat),
      lon: form.lon === '' ? null : Number(form.lon),
      state: form.state || null,
      cnty: form.cnty || null,
      wwffRef: form.wwffRef || null,
      qslSentVia: form.qslSentVia || null,
      qslRcvdVia: form.qslRcvdVia || null,
      lotwRcvd: form.lotwRcvd || 'N',
      eqslRcvd: form.eqslRcvd || 'N',
      contestId: form.contestId || null,
      srx: form.srx || null,
      stx: form.stx || null,
      satMode: form.satMode || null,
      email: form.email || null,
      qslVia: form.qslVia || null,
      grid: form.grid || null,
      qth: form.qth || null,
      name: form.name || null,
      iota: form.iota || null,
      sotaRef: form.sotaRef || null,
      potaRef: form.potaRef || null,
      propMode: form.propMode || null,
      satName: form.satName || null,
      qslSent: form.qslSent,
      qslRcvd: form.qslRcvd,
      lotwSent: form.lotwSent,
      eqslSent: form.eqslSent,
      deviceId: form.deviceId,
      rig: form.rig || null,
      antenna: form.antenna || null,
      peerAntenna: form.peerAntenna || null,
      confirmSource: form.confirmSource || null,
      remark: form.remark || null,
      notes: form.notes || null
    }
    if (form.id) {
      await api.put(`/qso/${form.id}`, payload)
      ElMessage.success('已更新')
    } else {
      await api.post(`/logbooks/${logbook.value.id}/qso`, payload)
      ElMessage.success('已新增')
    }
    editorVisible.value = false
    await load()
    await app.loadLogbooks()
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  await ElMessageBox.confirm(`确认删除与 ${row.callsign} 的通联记录？`, '删除确认', { type: 'warning' })
  await api.delete(`/qso/${row.id}`)
  ElMessage.success('已删除')
  await load()
  await app.loadLogbooks()
}

async function showQr(row) {
  qrRow.value = row
  qrMail.email = ''
  // 用后端拼好的完整地址：管理员在 localhost / 内网访问时，印出去的二维码
  // 和发出去的邮件链接才不会是 localhost
  try {
    const links = await api.get(`/qso/${row.id}/public-links`)
    qrUrl.value = links.confirmUrl
  } catch (e) {
    // 公开地址只能由后端按 public-base-url 拼；拿不到就不弹二维码，不自行拼域名（Docker 下会拼出 localhost）
    return
  }
  qrImage.value = await QRCode.toDataURL(qrUrl.value, { width: 320, margin: 1 })
  qrVisible.value = true
}

async function copyQrLink() {
  await navigator.clipboard.writeText(qrUrl.value)
  ElMessage.success('确认链接已复制')
}


/** 把确认 / 签收链接发给对方邮箱；链接由后端用公开地址拼，避免发出 localhost */
async function sendQrLink(kind) {
  if (!qrMail.email.trim()) {
    ElMessage.warning('请先填写对方邮箱')
    return
  }
  qrMailing.value = true
  try {
    const res = await api.post(`/qso/${qrRow.value.id}/send-link`, {
      email: qrMail.email.trim(),
      kind,
      lang: qrLang.value
    })
    ElMessage.success(`已发送${kind === 'sign' ? '签收' : '确认'}链接到 ${res?.to || qrMail.email}`)
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    qrMailing.value = false
  }
}

function printQr() {
  window.print()
}

function onFileChange(file) {
  importFile.value = file.raw
}


async function doImport() {
  if (!logbook.value) return
  if (!importFile.value && !importText.value.trim()) {
    ElMessage.warning('请选择文件或粘贴 ADIF 内容')
    return
  }
  importing.value = true
  try {
    const data = new FormData()
    if (importFile.value) data.append('file', importFile.value)
    if (importText.value.trim()) data.append('content', importText.value)
    data.append('skipDuplicates', String(skipDuplicates.value))
    // 缺失字段的默认值；文件里已有值的不覆盖
    if (importStationId.value) data.append('stationId', String(importStationId.value))
    if (importDeviceId.value) data.append('deviceId', String(importDeviceId.value))
    if (importStationCallsign.value.trim()) data.append('stationCallsign', importStationCallsign.value.trim())
    if (importOperatorCallsign.value.trim()) data.append('operatorCallsign', importOperatorCallsign.value.trim())
    if (importAntenna.value.trim()) data.append('antenna', importAntenna.value.trim())
    if (importTxPower.value !== null && importTxPower.value !== undefined && importTxPower.value !== '') {
      data.append('txPower', String(importTxPower.value).trim())
    }
    importResult.value = await api.post(
      `/logbooks/${logbook.value.id}/adif/import`, data,
      { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 300000 }
    )
    ElMessage.success(`导入完成，共 ${importResult.value.imported} 条`)
    await load()
    await app.loadLogbooks()
  } finally {
    importing.value = false
  }
}

async function exportAdif() {
  if (!logbook.value) return
  exportVisible.value = true
  try {
    const cat = await ensureAdifCatalog()
    if (!adifSelected.value.length) {
      adifPreset.value = 'all'
      adifSelected.value = [...(cat?.allFields || [])]
    }
  } catch (e) {
    exportVisible.value = false
    if (!e?._notified) ElMessage.error(e?.message || t('qso.exportFailed'))
  }
}

const exportVisible = ref(false)
const adifCatalog = ref(null)
const adifCatalogLoading = ref(false)
const adifPreset = ref('all')
const adifSelected = ref([])
const exportingAdif = ref(false)

function ensureAdifCatalog() {
  if (!logbook.value) return Promise.resolve(null)
  if (adifCatalog.value) return Promise.resolve(adifCatalog.value)
  adifCatalogLoading.value = true
  return api.get(`/logbooks/${logbook.value.id}/adif/export-fields`)
    .then((data) => {
      adifCatalog.value = data || { groups: [], presets: [], allFields: [], requiredFields: [] }
      return adifCatalog.value
    })
    .finally(() => { adifCatalogLoading.value = false })
}

function applyAdifPreset(key) {
  const p = (adifCatalog.value?.presets || []).find((x) => x.key === key)
  if (!p) return
  adifSelected.value = [...(p.fields || [])]
}

const adifPresetDesc = computed(() => {
  const p = (adifCatalog.value?.presets || []).find((x) => x.key === adifPreset.value)
  return p?.desc || '自定义字段：在下方分组中勾选要导出的字段（核心标识字段始终包含）。'
})

function syncAdifPresetFromSelection() {
  const sel = new Set(adifSelected.value)
  const match = (adifCatalog.value?.presets || []).find((p) =>
    p.fields?.length === sel.size && p.fields.every((tag) => sel.has(tag)))
  adifPreset.value = match ? match.key : 'custom'
}

function toggleAdifField(tag, checked) {
  const set = new Set(adifSelected.value)
  if (checked) set.add(tag)
  else set.delete(tag)
  for (const req of adifCatalog.value?.requiredFields || []) set.add(req)
  adifSelected.value = [...set]
  syncAdifPresetFromSelection()
}

function groupSelectedCount(g) {
  const sel = new Set(adifSelected.value)
  return (g.fields || []).filter((f) => sel.has(f.tag)).length
}
function groupAllChecked(g) {
  return (g.fields || []).length > 0 && groupSelectedCount(g) === g.fields.length
}
function groupIndeterminate(g) {
  const n = groupSelectedCount(g)
  return n > 0 && n < (g.fields || []).length
}
function toggleAdifGroup(g, checked) {
  const set = new Set(adifSelected.value)
  for (const f of g.fields || []) {
    if (checked) set.add(f.tag)
    else if (!f.required) set.delete(f.tag)
  }
  for (const req of adifCatalog.value?.requiredFields || []) set.add(req)
  adifSelected.value = [...set]
  syncAdifPresetFromSelection()
}

async function doExportAdif() {
  if (!logbook.value || !adifCatalog.value) return
  if (!adifSelected.value.length) {
    ElMessage.warning('请至少选择一个导出字段')
    return
  }
  const all = adifCatalog.value.allFields || []
  const selected = adifSelected.value
  const isAll = selected.length === all.length && all.every((tag) => selected.includes(tag))
  const params = new URLSearchParams()
  const preset = adifPreset.value
  if (preset && preset !== 'custom' && preset !== 'all') {
    params.set('preset', preset)
  } else if (!isAll) {
    params.set('fields', selected.join(','))
  }
  const qs = params.toString()
  const suffix = preset && preset !== 'custom' ? `-${preset}` : ''
  exportingAdif.value = true
  try {
    await downloadFile(`/logbooks/${logbook.value.id}/adif/export${qs ? '?' + qs : ''}`,
      `gbqlog-${logbook.value.id}${suffix}.adi`)
    ElMessage.success(t('qso.exportAdifDone'))
    exportVisible.value = false
  } catch (e) {
    // 拦截器弹过的（401/网络）不再重复弹；只有业务错误 JSON 由这里提示
    if (!e?._notified) ElMessage.error(e?.message || t('qso.exportFailed'))
  } finally {
    exportingAdif.value = false
  }
}

async function exportCsv() {
  if (!logbook.value) return
  const q = new URLSearchParams()
  if (filters.callsign) q.set('callsign', filters.callsign)
  if (filters.band) q.set('band', filters.band)
  if (filters.mode) q.set('mode', filters.mode)
  if (filters.qslSent) q.set('qslSent', filters.qslSent)
  if (filters.qslRcvd) q.set('qslRcvd', filters.qslRcvd)
  if (filters.keyword) q.set('keyword', filters.keyword)
  if (filters.dateRange?.length === 2) {
    q.set('start', localToUtc(`${filters.dateRange[0]}T00:00:00`))
    q.set('end', localToUtc(`${filters.dateRange[1]}T23:59:59`))
  }
  const suffix = q.toString() ? `?${q}` : ''
  try {
    await downloadFile(`/logbooks/${logbook.value.id}/qso/export${suffix}`, `gbqlog-${logbook.value.id}.csv`)
    ElMessage.success(t('qso.exportCsvDone'))
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || t('qso.exportFailed'))
  }
}
</script>

<style scoped>
.sat-via { font-size: 12px; margin-left: 4px; }

.filter-panel {
  margin-bottom: 14px;
}
.table-panel {
  overflow-x: auto;
}
.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.row-actions .el-button + .el-button {
  margin-left: 0;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 14px 16px;
  border-top: 1px solid var(--line);
}
.call {
  font-weight: 650;
}
.qso-form {
  padding-right: 6px;
}
/* 抽屉顶部的只读「地区」行：与表单字段区分开，提示这是派生值 */
.subdivision-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  margin: 0 0 14px;
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--panel-soft);
}
.section-title {
  font-weight: 700;
  font-size: 13px;
  color: var(--primary);
  margin: 6px 0 12px;
  padding-left: 9px;
  border-left: 3px solid var(--primary);
}
.readonly-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 16px;
  margin: 4px 0 14px;
  padding: 12px 14px;
  border: 1px dashed var(--line);
  border-radius: 10px;
  background: var(--panel-soft);
}
.archived-field :deep(.el-input__wrapper) {
  background: var(--panel-soft);
  cursor: pointer;
}
.archived-field :deep(.el-input__inner) {
  cursor: pointer;
}
.readonly-grid > div {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
  border-bottom: 1px dashed var(--line);
  padding-bottom: 4px;
}
.readonly-grid span {
  color: var(--muted);
  font-size: 12px;
  flex: none;
}
.readonly-grid b {
  font-size: 12px;
  font-weight: 600;
  text-align: right;
  overflow-wrap: anywhere;
}
@media (max-width: 640px) {
  .readonly-grid {
    grid-template-columns: 1fr;
  }
}
.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}
.grid-3 {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 0 12px;
}
.grid-4 {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 0 12px;
}
.mobile-qso-list {
  display: none;
}
.mobile-qso-card {
  padding: 12px 13px;
  min-height: 178px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 8px;
}
.mobile-qso-card header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}
.mobile-qso-card header b {
  font-size: 17px;
}
.mobile-qso-card header span {
  font-size: 12px;
}
.mobile-qso-meta {
  display: flex;
  align-items: center;
  flex-wrap: nowrap;
  gap: 8px;
  min-height: 22px;
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
}
.mobile-qso-meta > * { flex: none; }
.mobile-qso-meta > span:last-child { overflow: hidden; text-overflow: ellipsis; }
.mobile-qso-tags {
  display: flex;
  flex-wrap: nowrap;
  gap: 6px;
  min-height: 24px;
  overflow: hidden;
}
.mobile-qso-qth {
  font-size: 12px;
  color: var(--muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  min-height: 18px;
}
.qth-text {
  font-size: 12px;
  white-space: nowrap;
}
.mobile-qso-card footer {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--line);
}
.mobile-qso-card footer .el-button {
  width: 100%;
  height: 32px;
  margin-left: 0;
}
.mobile-filter-toggle { display: none; }
@media (max-width: 640px) {
  .qso-desktop-table,
  .qso-desktop-table + .el-table__empty-block {
    display: none;
  }
  .mobile-qso-list {
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 12px 10px 2px;
  }
  .mobile-filter-toggle {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    min-height: 32px;
    padding: 0 2px;
    border: 0;
    background: transparent;
    color: var(--text);
    font-size: 13px;
    font-weight: 600;
  }
  .mobile-filter-toggle em {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 18px;
    height: 18px;
    margin-left: 6px;
    padding: 0 5px;
    border-radius: 999px;
    background: var(--primary);
    color: #fff;
    font-size: 11px;
    font-style: normal;
  }
  .mobile-filter-toggle .el-icon {
    color: var(--muted);
    transition: transform .2s;
  }
  .mobile-filter-toggle .el-icon.open { transform: rotate(180deg); }
  .filter-body { display: none; }
  .filter-body.open { display: block; margin-top: 8px; }
}
.drawer-foot {
  position: sticky;
  bottom: 0;
  background: #fff;
  border-top: 1px solid var(--line);
  padding: 12px 0;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
.import-options {
  margin-top: 14px;
}
.import-tip {
  font-size: 12px;
  margin: -6px 0 12px;
  line-height: 1.6;
}
.import-result {
  margin-top: 14px;
}
.import-stats {
  display: flex;
  gap: 18px;
  margin-top: 10px;
  color: var(--muted);
  font-size: 13px;
}
.import-stats b {
  color: var(--text);
}
.qr-box {
  text-align: center;
  padding: 8px 0 4px;
}
.qr-img {
  width: 260px;
  height: 260px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
}
.qr-call {
  font-size: 15px;
  font-weight: 650;
  margin: 10px 0 2px;
}
.qr-meta {
  margin: 0;
  font-size: 12.5px;
}
.qr-url {
  margin: 8px 0 0;
  font-size: 10.5px;
  color: var(--muted);
  word-break: break-all;
}
.qr-tip {
  font-size: 12px;
  text-align: center;
  margin: 10px 0 0;
}
.qr-mail-form {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}
@media (max-width: 760px) {
  .grid-2, .grid-3, .grid-4 {
    grid-template-columns: 1fr;
  }
}
.flag {
  margin-right: 4px;
}
/* flag-icons 的 <span> 是空元素，靠 :before 撑开高度；这里让它与文字基线对齐 */
.flag-icon {
  margin-right: 5px;
  vertical-align: -0.15em;
  border-radius: 2px;
  box-shadow: 0 0 0 1px rgb(0 0 0 / 12%);
}


@media (max-width: 1000px) {
  .page-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
  }
  .page-head .toolbar,
  .filter-panel .toolbar {
    flex-wrap: wrap;
    width: 100%;
    row-gap: 8px;
  }
  .filter-panel .toolbar :deep(.el-input),
  .filter-panel .toolbar :deep(.el-select),
  .filter-panel .toolbar :deep(.el-date-editor) {
    width: 100% !important;
  }
}
/* 导出 ADIF 字段选择弹窗 */
.adif-loading { padding: 24px 0; text-align: center; }
.adif-tip { margin: 0 0 12px; font-size: 12.5px; line-height: 1.6; }
.adif-presets { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.adif-label { font-size: 12.5px; font-weight: 600; color: var(--text); white-space: nowrap; }
.adif-custom-tag {
  font-size: 11px;
  color: #d46b08;
  background: #fff7e6;
  border: 1px solid #ffd591;
  border-radius: 999px;
  padding: 1px 8px;
  white-space: nowrap;
}
.adif-preset-desc { margin: 8px 0 10px; font-size: 12px; min-height: 18px; }
.adif-field-groups {
  max-height: 48vh;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 4px;
}
.adif-group { border: 1px solid var(--line); border-radius: 10px; padding: 8px 12px 10px; background: #f8fafc; }
.adif-group-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 6px; }
.adif-group-head .muted { font-size: 11.5px; }
.adif-field-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 14px; }
.adif-field-grid .el-checkbox { margin-right: 0; height: 28px; }
.adif-field-grid :deep(.el-checkbox__label) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 12.5px;
}
.adif-field-label { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.adif-tag { font-size: 10.5px; color: var(--muted); }
.adif-req { font-size: 10px; color: #0f766e; background: #ccfbf1; border-radius: 4px; padding: 0 4px; }
.adif-selected-count { float: left; font-size: 12.5px; line-height: 32px; }
@media (max-width: 640px) {
  .adif-field-grid { grid-template-columns: 1fr; }
  .adif-presets :deep(.el-radio-group) { display: flex; flex-wrap: wrap; row-gap: 6px; }
  .adif-field-groups { max-height: 42vh; }
}
</style>
