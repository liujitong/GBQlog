<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">{{ t('nav.qsl') }}</h2>
        <p class="page-sub">{{ logbook ? logbook.name : '请先创建日志簿' }}</p>
      </div>
      <div class="toolbar">
        <el-button :icon="Refresh" @click="load">刷新</el-button>
        <el-button :icon="Picture" @click="openImageManager">卡片图片</el-button>
        <el-button type="primary" :icon="Plus" :disabled="!canWrite" @click="openCreate">新建卡片</el-button>
      </div>
    </div>

    <el-tabs v-model="tab">
      <el-tab-pane label="寄卡管理" name="cards">
        <div class="panel panel-pad filter-panel">
          <div class="toolbar">
            <el-select v-model="filters.status" placeholder="状态" clearable style="width: 140px" @change="search">
              <el-option v-for="s in statusOptions" :key="s.value" :label="s.label" :value="s.value" />
            </el-select>
            <el-input v-model="filters.keyword" placeholder="呼号 / 卡片号 / 邮寄单号" clearable
                      style="width: 230px" @keyup.enter="search" />
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button :icon="Refresh" @click="reset">重置</el-button>
            <el-button type="warning" plain @click="showOutNotSigned">寄出未签收</el-button>
            <el-button type="primary" plain :disabled="!selectedRows.length" @click="openBulk">
              批量操作（{{ selectedRows.length }}）
            </el-button>
          </div>
        </div>

        <div class="panel table-panel">
          <el-table :data="rows" v-loading="loading" class="desktop-only-table qsl-desktop-table" style="width: 100%"
                    @selection-change="onSelection" @row-dblclick="openEdit">
            <el-table-column type="selection" width="40" />
            <el-table-column label="时间 (本地)" width="136">
              <template #default="{ row }">{{ utcToLocal(rowTime(row)) }}</template>
            </el-table-column>
            <el-table-column label="呼号" width="96">
              <template #default="{ row }">
                <span class="call-cell" :title="row.qsoCount > 1 ? `关联 ${row.qsoCount} 条 QSO` : undefined">
                  <span class="mono call">{{ row.contactCallsign || '—' }}</span>
                  <span v-if="row.qsoCount > 1" class="qso-count">×{{ row.qsoCount }}</span>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="波段 / 模式" width="100">
              <template #default="{ row }">
                <template v-if="row.qso?.band || row.qso?.mode">
                  <el-tag v-if="row.qso?.band" size="small" effect="plain">{{ row.qso.band }}</el-tag>
                  <span v-if="row.qso?.mode" class="mode-text">{{ row.qso.mode }}</span>
                </template>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="RST" width="88">
              <template #default="{ row }"><span class="mono">{{ rstText(row.qso) }}</span></template>
            </el-table-column>
            <el-table-column label="台站" width="104" show-overflow-tooltip>
              <template #default="{ row }">{{ row.qso?.stationName || '—' }}</template>
            </el-table-column>
            <el-table-column label="DXCC" width="122" show-overflow-tooltip>
              <template #default="{ row }">
                <template v-if="row.qso && (row.qso.country || row.qso.countryZh)">
                  <CountryTag :item="row.qso" />
                  <span v-if="subdivisionText(row.qso)" class="muted region-text"> · {{ subdivisionText(row.qso) }}</span>
                </template>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="QTH" width="72">
              <template #default="{ row }"><span class="mono qth-text">{{ qthText(row.qso) }}</span></template>
            </el-table-column>
            <el-table-column prop="qslNo" label="卡片号" width="114" show-overflow-tooltip>
              <template #default="{ row }"><span class="mono small">{{ row.qslNo }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="94">
              <template #default="{ row }">
                <div class="status-stack">
                  <el-tag size="small" :type="statusType(row.status)" effect="plain">{{ statusText(row.status) }}</el-tag>
                  <span v-if="row.signedAt" class="time-mini ok-text">{{ shortTime(row.signedAt) }}</span>
                  <span v-else-if="row.sentAt" class="time-mini muted">{{ shortTime(row.sentAt) }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="卡面" width="56">
              <template #default="{ row }">
                <template v-if="row.faceState === 'OK' || (!row.faceState && cardImageUrl(row))">
                  <el-image :src="cardImageUrl(row)" fit="cover" referrerpolicy="no-referrer"
                            class="face-thumb" :preview-src-list="[cardImageUrl(row)]" preview-teleported
                            :title="row.imageName || row.imageCode || '电子卡'">
                    <template #error><span class="muted small">无图</span></template>
                  </el-image>
                </template>
                <el-tooltip v-else
                            :content="row.faceState === 'INVALID' ? '卡面图片失效，请重新上传' : '卡面缺失，请到卡面巡检补图'"
                            placement="top">
                  <el-tag size="small" :type="row.faceState === 'INVALID' ? 'warning' : 'danger'" effect="plain">
                    {{ row.faceState === 'INVALID' ? '失效' : '缺失' }}
                  </el-tag>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="128" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-tooltip v-if="primaryAction(row)" :content="primaryAction(row).label" placement="top">
                    <el-button circle size="small" plain :type="primaryAction(row).type"
                               :icon="primaryAction(row).icon" @click="act(row, primaryAction(row).status)" />
                  </el-tooltip>
                  <el-tooltip v-else content="已完成" placement="top">
                    <span class="op-done-circle"><el-icon><CircleCheckFilled /></el-icon></span>
                  </el-tooltip>
                  <el-tooltip content="编辑" placement="top">
                    <el-button circle size="small" :icon="Edit" @click="openEdit(row)" />
                  </el-tooltip>
                  <el-tooltip content="签收确认链接" placement="top">
                    <el-button circle size="small" :icon="Picture" @click="openSendSign(row)" />
                  </el-tooltip>
                  <el-tooltip content="删除" placement="top">
                    <el-button circle size="small" type="danger" plain :icon="Delete" @click="remove(row)" />
                  </el-tooltip>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <!-- 手机端卡片流：与通联列表同一套块尺寸，避免宽表格被右侧操作列占满 -->
          <div class="mobile-card-list qsl-mobile-list" v-loading="loading">
            <article v-for="row in rows" :key="row.id" class="qsl-mobile-card">
              <div class="qmc-head">
                <span class="mono qmc-no">{{ row.qslNo }}</span>
                <div class="qmc-tags">
                  <el-tag size="small" effect="plain" :type="row.direction === 'OUT' ? 'warning' : 'success'">
                    {{ row.direction === 'OUT' ? '寄出' : '收到' }}
                  </el-tag>
                  <el-tag size="small" effect="plain" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
                </div>
              </div>
              <div class="qmc-main">
                <div class="qmc-call">
                  <div class="qmc-call-main">
                    <span class="mono strong">{{ row.contactCallsign || '—' }}</span>
                    <CountryTag
                      v-if="row.qso && (row.qso.country || row.qso.countryZh || row.qso.countryEn || row.qso.flagIso2)"
                      :item="row.qso"
                      class="qmc-country"
                    />
                    <span v-if="subdivisionText(row.qso)" class="qmc-region">{{ subdivisionText(row.qso) }}</span>
                  </div>
                  <span v-if="row.qsoCount > 1" class="qmc-count">关联 {{ row.qsoCount }} 条 QSO</span>
                </div>
                <div class="qmc-meta">
                  <span>{{ mailWayText(row.mailWay) }}</span>
                  <span>{{ viaText(row.qslVia) }}</span>
                </div>
                <div class="qmc-meta">
                  <span class="mono">{{ row.mailNo || row.trackingNo || '无邮件号' }}</span>
                  <span v-if="row.faceState !== 'OK' && row.faceState !== 'INVALID'" class="warn">卡面缺失</span>
                  <span v-else-if="row.faceState === 'INVALID'" class="warn">卡面失效</span>
                </div>
                <div class="qmc-meta">
                  <span>{{ utcToLocal(row.sentAt || row.receivedAt) }}</span>
                  <span v-if="row.direction === 'OUT'" :class="row.signedAt ? 'muted' : 'warn'">
                    {{ row.signedAt ? '签收 ' + utcToLocal(row.signedAt) : '未签收' }}
                  </span>
                  <span v-else>收卡</span>
                </div>
              </div>
              <div class="qmc-foot">
                <el-button v-if="primaryAction(row)" :type="primaryAction(row).type" size="small"
                           @click="act(row, primaryAction(row).status)">
                  {{ primaryAction(row).label }}
                </el-button>
                <span v-else class="qmc-done">已完成</span>
                <el-button size="small" @click="openEdit(row)">编辑</el-button>
                <el-dropdown trigger="click" @command="(cmd) => onRowCommand(cmd, row)">
                  <el-button size="small" class="op-more">
                    更多<el-icon class="el-icon--right"><ArrowDown /></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item v-if="row.direction === 'OUT' && row.status === 'PENDING'" command="queue">排期</el-dropdown-item>
                      <el-dropdown-item v-if="row.direction === 'OUT' && row.status === 'PENDING'" command="ignore">无需寄</el-dropdown-item>
                      <el-dropdown-item v-if="row.direction === 'OUT' && !['SIGNED', 'IGNORED'].includes(row.status)" command="send-sign">
                        签收确认链接
                      </el-dropdown-item>
                      <el-dropdown-item command="remove" divided class="danger-item">删除</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </article>
            <div v-if="!rows.length && !loading" class="mobile-empty muted">暂无卡片</div>
          </div>

          <div class="pager">
            <el-pagination v-model:current-page="page" v-model:page-size="size" :total="total"
                           layout="total, sizes, prev, pager, next" :page-sizes="[20, 50, 100]"
                           @current-change="load" @size-change="search" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="收卡管理" name="received" lazy>
        <div class="panel panel-pad filter-panel">
          <div class="toolbar">
            <el-select v-model="receivedFilters.status" placeholder="收卡状态" clearable style="width: 150px" @change="searchReceived">
              <el-option label="已收到" value="RECEIVED" />
              <el-option label="未收到" value="PENDING" />
            </el-select>
            <el-input v-model="receivedFilters.keyword" placeholder="搜索呼号" clearable
                      style="width: 220px" @keyup.enter="searchReceived" />
            <el-button type="primary" :icon="Search" @click="searchReceived">查询</el-button>
            <el-button :icon="Refresh" @click="searchReceived">刷新</el-button>
            <el-button type="success" plain :icon="Plus" :disabled="!canWrite" @click="openReceivedCard()">新增收卡（无 QSO）</el-button>
            <div class="spacer"></div>

          </div>
          <div class="qsl-stats">
            <div class="qsl-stat"><span class="muted">QSO 总数</span><b>{{ receivedStats.total }}</b></div>
            <div class="qsl-stat"><span class="muted">已收到来卡</span><b class="ok">{{ receivedStats.received }}</b></div>
            <div class="qsl-stat"><span class="muted">未收到</span><b>{{ receivedStats.pending }}</b></div>
            <div class="qsl-stat"><span class="muted">无 QSO 来卡</span><b>{{ receivedStats.unbound ?? 0 }}</b></div>
          </div>
        </div>

        <div class="panel table-panel">
          <el-table :data="receivedRows" v-loading="loadingReceived" class="desktop-only-table qsl-desktop-table"
                    style="width: 100%" @row-dblclick="openReceivedDetail">
            <el-table-column label="时间 (本地)" width="126">
              <template #default="{ row }">{{ utcToLocal(row.qsoTimeUtc) }}</template>
            </el-table-column>
            <el-table-column label="呼号" width="96">
              <template #default="{ row }"><span class="mono call">{{ row.callsign }}</span></template>
            </el-table-column>
            <el-table-column label="波段 / 模式" width="100">
              <template #default="{ row }">
                <template v-if="row.band || row.mode">
                  <el-tag v-if="row.band" size="small" effect="plain">{{ row.band }}</el-tag>
                  <span v-if="row.mode" class="mode-text">{{ row.mode }}</span>
                </template>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="RST" width="88">
              <template #default="{ row }"><span class="mono">{{ rstText(row) }}</span></template>
            </el-table-column>
            <el-table-column label="台站" width="102" show-overflow-tooltip>
              <template #default="{ row }">{{ row.stationName || '—' }}</template>
            </el-table-column>
            <el-table-column label="DXCC" width="122" show-overflow-tooltip>
              <template #default="{ row }">
                <template v-if="row.kind !== 'CARD' && (row.country || row.countryZh)">
                  <CountryTag :item="row" />
                  <span v-if="subdivisionText(row)" class="muted region-text"> · {{ subdivisionText(row) }}</span>
                </template>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="QTH" width="72">
              <template #default="{ row }"><span class="mono qth-text">{{ qthText(row) }}</span></template>
            </el-table-column>
            <el-table-column label="收卡状态" width="104">
              <template #default="{ row }">
                <el-tag v-if="row.kind === 'CARD'" size="small" type="info" effect="plain">无 QSO 来卡</el-tag>
                <el-tag v-else size="small" :type="row.received ? 'success' : 'info'" effect="plain">
                  {{ row.received ? '已收到' : '未收到' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="收卡日期" width="90">
              <template #default="{ row }">{{ row.qslRcvdDate || '—' }}</template>
            </el-table-column>
            <el-table-column label="收卡方式" width="72">
              <template #default="{ row }">{{ viaText(row.qslRcvdVia) || '—' }}</template>
            </el-table-column>
            <el-table-column label="备注" min-width="88" show-overflow-tooltip>
              <template #default="{ row }">{{ row.kind === 'CARD' ? (row.remark || row.note || '—') : (row.remark || '—') }}</template>
            </el-table-column>
            <el-table-column label="操作" width="84" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-tooltip content="编辑" placement="top">
                    <el-button circle size="small" :icon="Edit"
                               @click="row.kind === 'CARD' ? openReceivedCard(row) : openReceived(row)" />
                  </el-tooltip>
                  <template v-if="row.kind === 'CARD'">
                    <el-tooltip content="删除" placement="top">
                      <el-button circle size="small" type="danger" plain :icon="Delete" @click="removeUnboundCard(row)" />
                    </el-tooltip>
                  </template>
                  <template v-else>
                    <el-tooltip v-if="!row.received" content="标记收到" placement="top">
                      <el-button circle size="small" type="success" :icon="CircleCheck" @click="openReceived(row, true)" />
                    </el-tooltip>
                    <el-tooltip v-else content="撤销收到" placement="top">
                      <el-button circle size="small" type="warning" plain :icon="Refresh" @click="undoReceived(row)" />
                    </el-tooltip>
                  </template>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <!-- 手机端收卡卡片流 -->
          <div class="mobile-card-list received-mobile-list" v-loading="loadingReceived">
            <article v-for="row in receivedRows" :key="row.kind + '-' + row.id" class="qsl-mobile-card">
              <div class="qmc-head">
                <div class="qmc-call-main">
                  <span class="mono strong qmc-callname">{{ row.callsign }}</span>
                  <CountryTag
                    v-if="row.country || row.countryZh || row.countryEn || row.flagIso2"
                    :item="row"
                    class="qmc-country"
                  />
                  <span v-if="subdivisionText(row)" class="qmc-region">{{ subdivisionText(row) }}</span>
                </div>
                <div class="qmc-tags">
                  <el-tag v-if="row.kind === 'CARD'" size="small" type="info" effect="plain">无 QSO 来卡</el-tag>
                  <el-tag size="small" :type="row.received ? 'success' : 'info'" effect="plain">
                    {{ row.received ? '已收到' : '未收到' }}
                  </el-tag>
                </div>
              </div>
              <div class="qmc-main">
                <div class="qmc-meta">
                  <span>通联时间</span><span class="mono">{{ utcToLocal(row.qsoTimeUtc) }}</span>
                </div>
                <div class="qmc-meta">
                  <span>波段 / 模式</span>
                  <span class="mono">{{ row.kind === 'CARD' ? '— / —' : (row.band || '—') + ' / ' + (row.mode || '—') }}</span>
                </div>
                <div class="qmc-meta">
                  <span>收卡日期 / 方式</span>
                  <span>{{ row.qslRcvdDate || '—' }} · {{ viaText(row.qslRcvdVia) }}</span>
                </div>
                <div class="qmc-meta">
                  <span>备注</span><span class="qmc-remark">{{ row.remark || '—' }}</span>
                </div>
              </div>
              <div class="qmc-foot">
                <template v-if="row.kind === 'CARD'">
                  <el-button size="small" type="primary" plain @click="openReceivedCard(row)">编辑</el-button>
                  <el-button size="small" type="danger" plain @click="removeUnboundCard(row)">删除</el-button>
                  <span class="qmc-done muted-done">无 QSO</span>
                </template>
                <template v-else>
                  <el-button v-if="!row.received" size="small" type="success" @click="openReceived(row, true)">标记收到</el-button>
                  <el-button v-else size="small" type="warning" plain @click="undoReceived(row)">撤销收到</el-button>
                  <el-button size="small" @click="openReceived(row)">编辑</el-button>
                  <span class="qmc-done" :class="{ 'muted-done': !row.received }">{{ row.received ? '已收卡' : '待收卡' }}</span>
                </template>
              </div>
            </article>
            <div v-if="!receivedRows.length && !loadingReceived" class="mobile-empty muted">暂无收卡记录</div>
          </div>

          <div class="pager">
            <el-pagination v-model:current-page="receivedPage" v-model:page-size="receivedSize"
                           :total="receivedTotal" layout="total, sizes, prev, pager, next"
                           :page-sizes="[20, 50, 100]" @current-change="loadReceived" @size-change="searchReceived" />
          </div>

        </div>
      </el-tab-pane>

      <el-tab-pane label="收发往来账" name="exchange" lazy>
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 10px">
            <el-input v-model="exchangeKeyword" class="mono" placeholder="搜索呼号" clearable
                      style="width: 220px" @keyup.enter="loadExchange" />
            <el-button type="primary" :icon="Search" @click="loadExchange">查询</el-button>
            <el-button :icon="Refresh" @click="loadExchange">刷新</el-button>
          </div>

          <el-table :data="exchanges" v-loading="loadingExchange" class="qsl-desktop-table" style="width: 100%">
            <el-table-column label="呼号" width="160">
              <template #default="{ row }"><span class="mono strong">{{ row.callsign }}</span></template>
            </el-table-column>
            <el-table-column label="来卡" width="120">
              <template #default="{ row }">
                <el-tag size="small" :type="row.receive === 'Y' ? 'success' : 'info'" effect="plain">
                  {{ row.receive === 'Y' ? '已收到' : '未收到' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="寄出" width="120">
              <template #default="{ row }">
                <el-tag size="small" :type="row.send === 'Y' ? 'warning' : 'info'" effect="plain">
                  {{ row.send === 'Y' ? '已寄出' : '未寄出' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="cardCount" label="累计来卡" width="110" align="right" />
            <el-table-column label="最后更新" min-width="160">
              <template #default="{ row }"><span class="muted">{{ utcToLocal(row.updatedAt) }}</span></template>
            </el-table-column>
            <template #empty>
              <span class="muted">
                {{ exchangeError ? '收发往来账加载失败，请稍后重试' : '该日志簿还没有卡片往来记录' }}
              </span>
            </template>
          </el-table>
          <div class="pager">
            <el-pagination v-model:current-page="exchangePage" v-model:page-size="exchangeSize"
                           :total="exchangeTotal" layout="total, sizes, prev, pager, next"
                           :page-sizes="[20, 50, 100]" @current-change="loadExchange" @size-change="searchExchange" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="auth.isAdmin" label="卡面巡检" name="faces" lazy>
        <div class="panel panel-pad">
          <div class="toolbar" style="margin-bottom: 10px">
            <el-select v-model="faceIssueFilter" style="width: 150px">
              <el-option label="全部问题" value="ALL" />
              <el-option label="卡面缺失" value="MISSING" />
              <el-option label="卡面失效" value="INVALID" />
            </el-select>
            <el-button :icon="Refresh" :loading="faceIssueLoading" @click="loadFaceIssues">刷新巡检</el-button>
            <el-button :loading="faceMigrating" @click="migrateLegacyFaces">迁移遗留外链</el-button>
            <span class="muted">共 {{ filteredFaceIssues.length }} 条；实体卡请选择图片库卡面，失效可重新上传；电子卡请选择邮件模板背景图。</span>
          </div>
          <el-table :data="filteredFaceIssues" v-loading="faceIssueLoading" size="small" style="width: 100%">
            <el-table-column label="卡号 / 对方" min-width="150">
              <template #default="{ row }">
                <div class="mono strong">{{ row.qslNo }}</div>
                <div class="mono muted">{{ row.contactCallsign || '—' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="方向 / 状态" width="105">
              <template #default="{ row }">
                <div>{{ row.direction === 'OUT' ? '寄出' : '收到' }}</div>
                <el-tag size="small" effect="plain">{{ statusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="台站" min-width="130">
              <template #default="{ row }">
                <div>{{ row.stationName || '—' }}</div>
                <div class="mono muted small">{{ row.stationCallsign || '—' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="当前卡面" min-width="170">
              <template #default="{ row }">
                <div class="small">{{ row.imageName || row.imageCode || '（无编号）' }}</div>
                <div v-if="row.imageCode" class="mono muted small">{{ row.imageCode }}</div>
                <div class="muted small" style="word-break: break-all">{{ row.imageUrl || '（无地址）' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="原因" width="190">
              <template #default="{ row }">
                <el-tag size="small" :type="row.faceState === 'INVALID' ? 'warning' : 'danger'" effect="plain">
                  {{ row.faceIssue || '卡面缺失' }}
                </el-tag>
                <div class="muted small" style="margin-top: 4px">{{ row.cardType === 'PHYSICAL' ? '实体卡' : '电子卡' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="逐条补图" min-width="250">
              <template #default="{ row }">
                <el-select v-if="row.cardType === 'PHYSICAL'" v-model="row.repairImageCode" filterable clearable
                           placeholder="选择图片库卡面" style="width: 100%">
                  <el-option v-for="img in qslImages" :key="img.id" :disabled="img.faceState === 'INVALID'"
                             :label="`${img.name || img.code}${img.name && img.name !== img.code ? ' · ' + img.code : ''}${img.faceState === 'INVALID' ? '（图片失效）' : ''}`"
                             :value="img.code" />
                </el-select>
                <el-select v-else v-model="row.repairTemplateId" filterable clearable
                           placeholder="选择电子 QSL 模板" style="width: 100%">
                  <el-option v-for="t in eqslTemplates" :key="t.id" :disabled="!t.backgroundUrl"
                             :label="`${t.name}${t.backgroundUrl ? '' : '（未上传背景图）'}`" :value="t.id" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="160" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button type="primary" size="small" :loading="faceRepairingId === row.id"
                             @click="repairFaceIssue(row)">修复</el-button>
                  <el-upload v-if="row.cardType === 'PHYSICAL'" :auto-upload="false" :show-file-list="false"
                             accept="image/*" :on-change="(f) => uploadFaceIssue(row, f)">
                    <el-button size="small" :loading="faceUploadingId === row.id">重新上传</el-button>
                  </el-upload>
                </div>
              </template>
            </el-table-column>
            <template #empty><span class="muted">没有卡面缺失或失效的卡片</span></template>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 新建 / 编辑卡片 -->
    <el-dialog v-model="editorVisible" :title="form.id ? '编辑卡片' : '新建卡片'" width="560px" destroy-on-close>
      <el-form :model="form" label-width="96px">
        <div class="grid-2">
          <el-form-item label="方向" required>
            <el-radio-group v-model="form.direction" @change="onDirectionChange">
              <el-radio value="OUT">寄出</el-radio>
              <el-radio value="IN">收到</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="form.status" style="width: 100%">
              <el-option v-for="s in formStatusOptions" :key="s.value" :label="s.label" :value="s.value" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="关联 QSO（可多选）">
          <el-select v-model="form.qsoIds" filterable clearable multiple remote :remote-method="searchQso"
                     :loading="searchingQso" placeholder="可关联同一呼号的多条通联（可选）" style="width: 100%">
            <el-option v-for="q in qsoOptions" :key="q.id"
                       :label="`${q.callsign} · ${q.band || ''} ${q.mode || ''} · ${utcToLocal(q.qsoTimeUtc)}`"
                       :value="q.id" />
          </el-select>
          <el-checkbox v-model="qsoHideCardSent" style="margin-top: 4px" @change="onQsoFilterChange">
            仅显示未发送卡片的通联记录
          </el-checkbox>
        </el-form-item>
        <el-form-item label="对方呼号">
          <el-input v-model="form.contactCallsign" class="mono" placeholder="未关联 QSO 时手工填写" />
        </el-form-item>
        <div class="grid-2">
          <el-form-item :label="form.direction === 'IN' ? '收卡方式' : '寄卡方式'">
            <el-select v-model="form.qslVia" clearable placeholder="请选择" style="width: 100%"
                       @change="onViaChange">
              <el-option v-for="v in QSL_VIAS" :key="v.value" :label="v.label" :value="v.value" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="form.direction === 'OUT' && isDirect" label="邮寄方式" required>
            <el-select v-model="form.mailWay" filterable style="width: 100%">
              <el-option v-for="w in MAIL_WAYS" :key="w.value" :label="w.label" :value="w.value" />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item v-if="form.direction === 'OUT' && (isRegistered || isCourier)" :label="isCourier ? '运单号' : '邮件号'" required>
          <el-input v-model="form.mailNo" class="mono"
                    :placeholder="isCourier ? '快递运单号' : '挂号信编号，如 XA123456789CN'" />
        </el-form-item>

        <el-form-item label="卡片来源" required>
          <el-radio-group v-model="form.cardType" @change="onCardTypeChange">
            <el-radio value="PHYSICAL">实体卡（从卡片图片库选）</el-radio>
            <el-radio value="ELECTRONIC">电子卡（用邮件模板背景图）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="卡面" required>
          <template v-if="form.cardType === 'PHYSICAL'">
            <div style="display: flex; gap: 8px; width: 100%">
              <el-select v-model="form.imageCode" filterable clearable style="flex: 1"
                         placeholder="必选：按编号选择卡片图片">
                <el-option v-for="img in qslImages" :key="img.id" :disabled="img.faceState === 'INVALID'"
                           :label="`${img.name || img.code}${img.name && img.name !== img.code ? ' · ' + img.code : ''}${img.faceState === 'INVALID' ? '（图片失效）' : ''}`"
                           :value="img.code" />
              </el-select>
              <el-button :icon="Picture" :disabled="!form.imageCode" @click="editSelectedImage">编辑图片</el-button>
              <el-button :icon="Picture" @click="openImageManager">管理图片</el-button>
            </div>
          </template>
          <template v-else>
            <el-select v-model="form.eqslTemplateId" filterable clearable style="width: 100%"
                       placeholder="选择电子 QSL 邮件模板背景图" @change="onTemplateChange">
              <el-option v-for="t in eqslTemplates" :key="t.id"
                         :disabled="!t.backgroundUrl"
                         :label="`${t.name}${t.backgroundUrl ? '' : '（未上传背景图）'}`" :value="t.id" />
            </el-select>
            <div v-if="!validEqslTemplates.length" class="face-hint">
              还没有带背景图的电子 QSL 模板，请先到
              <el-link type="primary" href="/qsl-email">电子 QSL → 图片模板</el-link>
              上传背景照片。
            </div>
          </template>
          <el-image v-if="selectedImageUrl" :src="selectedImageUrl" fit="contain" referrerpolicy="no-referrer"
                    style="max-height: 120px; margin-top: 8px; border-radius: 6px"
                    :preview-src-list="[selectedImageUrl]" preview-teleported />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.note" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editorVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 无 QSO 来卡：只记录呼号/收卡日期/方式/备注，不含图片与邮寄信息 -->
    <el-dialog v-model="receivedCardVisible" :title="receivedCardForm.id ? '编辑无 QSO 来卡' : '新增收卡（无 QSO）'" width="480px" destroy-on-close>
      <el-form :model="receivedCardForm" label-width="96px">
        <el-form-item label="对方呼号" required>
          <el-input v-model="receivedCardForm.callsign" class="mono" placeholder="例如 JA1XXX" />
        </el-form-item>
        <el-form-item label="收卡日期">
          <el-date-picker v-model="receivedCardForm.date" type="date" value-format="YYYY-MM-DD"
                          placeholder="默认今天" style="width: 100%" />
        </el-form-item>
        <el-form-item label="收卡方式">
          <el-select v-model="receivedCardForm.qslVia" clearable style="width: 100%">
            <el-option v-for="v in QSL_VIAS" :key="v.value" :label="v.label" :value="v.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡片来源" required>
          <el-radio-group v-model="receivedCardForm.cardType" @change="onReceivedCardTypeChange">
            <el-radio value="PHYSICAL">实体卡</el-radio>
            <el-radio value="ELECTRONIC">电子卡</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="卡面" required>
          <el-select v-if="receivedCardForm.cardType === 'PHYSICAL'" v-model="receivedCardForm.imageCode"
                     filterable clearable placeholder="请选择卡片图片库中的卡面" style="width: 100%">
            <el-option v-for="img in qslImages" :key="img.id" :disabled="img.faceState === 'INVALID'"
                       :label="`${img.name || img.code}${img.name && img.name !== img.code ? ' · ' + img.code : ''}${img.faceState === 'INVALID' ? '（图片失效）' : ''}`"
                       :value="img.code" />
          </el-select>
          <template v-else>
            <el-select v-model="receivedCardForm.eqslTemplateId" filterable clearable style="width: 100%"
                       placeholder="选择电子 QSL 邮件模板背景图" @change="onReceivedTemplateChange">
              <el-option v-for="t in eqslTemplates" :key="t.id" :disabled="!t.backgroundUrl"
                         :label="`${t.name}${t.backgroundUrl ? '' : '（未上传背景图）'}`" :value="t.id" />
            </el-select>
            <div v-if="!validEqslTemplates.length" class="face-hint">
              还没有带背景图的电子 QSL 模板，请先到
              <el-link type="primary" href="/qsl-email">电子 QSL → 图片模板</el-link>
              上传背景照片。
            </div>
          </template>
          <el-image v-if="receivedFaceUrl" :src="receivedFaceUrl" fit="contain" referrerpolicy="no-referrer"
                    style="max-height: 100px; margin-top: 8px; border-radius: 6px"
                    :preview-src-list="[receivedFaceUrl]" preview-teleported />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="receivedCardForm.note" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="receivedCardVisible = false">取消</el-button>
        <el-button type="primary" :loading="receivedCardSaving" @click="saveReceivedCard">保存</el-button>
      </template>
    </el-dialog>

    <!-- QSL 卡片图片库：老版本「QSL 卡片管理」，按编号管理卡面图 -->
    <el-dialog v-model="imageManagerVisible" title="QSL 卡片管理" width="760px" destroy-on-close>
      <div class="toolbar" style="margin-bottom: 10px">
        <el-input v-model="imageKeyword" class="mono" placeholder="搜索编号 / 名称" clearable
                  style="width: 220px" @keyup.enter="loadImages" />
        <el-button :icon="Search" @click="loadImages">查询</el-button>
        <el-button v-if="auth.isAdmin" type="primary" :icon="Plus" @click="openImageForm()">新增卡片图片</el-button>
      </div>
      <el-table :data="qslImages" size="small" max-height="430" style="width: 100%">
        <el-table-column prop="code" label="编号" width="120">
          <template #default="{ row }"><span class="mono strong">{{ row.code }}</span></template>
        </el-table-column>
        <el-table-column label="预览" width="120" align="center">
          <template #default="{ row }">
            <el-image :src="row.imageUrl" fit="cover" style="width: 72px; height: 46px; border-radius: 4px"
                      :preview-src-list="[cardImageUrl(row)]" preview-teleported>
              <template #error><span class="muted small">无图</span></template>
            </el-image>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
        <el-table-column prop="note" label="备注" min-width="140" show-overflow-tooltip />
        <el-table-column v-if="auth.isAdmin" label="操作" width="150" fixed="right" class-name="ops-col">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button text size="small" @click="openImageForm(row)">编辑</el-button>
              <el-button text type="danger" size="small" @click="removeImage(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <el-dialog v-model="imageFormVisible" :title="imageForm.id ? '编辑卡片图片' : '新增卡片图片'" width="520px">
      <el-form :model="imageForm" label-width="92px">
        <el-form-item v-if="imageForm.id" label="系统编号">
          <el-input :model-value="imageForm.code" readonly class="mono" />
        </el-form-item>
        <el-form-item v-else label="编号">
          <span class="muted">保存后由系统自动生成</span>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="imageForm.name" placeholder="自定义名称，如：2026 秋季通联卡" maxlength="64" />
        </el-form-item>
        <el-form-item label="本地图片">
          <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
            <el-upload drag :auto-upload="false" :show-file-list="false" accept="image/*"
                       :on-change="onPickImageFile" style="width: 220px">
              <div class="upload-box">
                <el-icon><UploadFilled /></el-icon>
                <span>{{ uploadingImage ? '上传中…' : '点击或拖拽图片，≤5MB' }}</span>
              </div>
            </el-upload>
            <span class="muted small">上传成功后会自动填入地址；外部图床 URL 可直接粘贴到下方。</span>
          </div>
        </el-form-item>
        <el-form-item label="图片地址" required>
          <el-input v-model="imageForm.imageUrl" placeholder="上传后自动填入，也可直接填 URL" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="imageForm.note" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <el-image v-if="imageForm.imageUrl" :src="imageForm.imageUrl" fit="contain"
                style="max-width: 120px; max-height: 80px; margin-left: 92px; border: 1px solid #e2e8f0; border-radius: 6px"
                :preview-src-list="[imageForm.imageUrl]" preview-teleported />
      <template #footer>
        <el-button @click="imageFormVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingImage" @click="saveImage">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="bulkVisible" title="批量操作 QSL 卡片" width="520px" destroy-on-close>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
                :title="`已选择 ${selectedRows.length} 张卡片；单张失败不影响其余，结果会逐条提示。`" />
      <el-form :model="bulkForm" label-width="96px">
        <el-form-item label="操作">
          <el-select v-model="bulkForm.action" style="width: 100%">
            <el-option label="标记寄出" value="SENT" />
            <el-option label="标记收到" value="RECEIVED" />
            <el-option label="无需寄出" value="IGNORED" />
            <el-option label="仅更新邮寄信息" value="" />
          </el-select>
        </el-form-item>
        <el-form-item label="邮寄方式">
          <el-select v-model="bulkForm.mailWay" clearable filterable style="width: 100%">
            <el-option v-for="w in MAIL_WAYS" :key="w.value" :label="w.label" :value="w.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="bulkNeedsNo" :label="bulkForm.mailWay === 'COURIER' ? '运单号' : '邮件号'">
          <el-input v-model="bulkForm.mailNo" class="mono" placeholder="可选；挂号信/快递必填" />
        </el-form-item>
        <el-form-item label="卡片图片">
          <el-select v-model="bulkForm.imageCode" clearable filterable style="width: 100%"
                     placeholder="按编号选择（可选）">
            <el-option v-for="img in qslImages" :key="img.id" :label="img.name || img.code" :value="img.code" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bulkVisible = false">取消</el-button>
        <el-button type="primary" :loading="bulkSaving" @click="submitBulk">执行</el-button>
      </template>
    </el-dialog>

    <!-- 收卡编辑 -->
    <el-dialog v-model="receivedDialogVisible" :title="receivedDialogTitle" width="480px" destroy-on-close>
      <el-form :model="receivedForm" label-width="90px">
        <el-form-item label="呼号"><span class="mono strong">{{ receivedForm.callsign }}</span></el-form-item>
        <el-form-item label="已收到">
          <el-switch v-model="receivedForm.received" active-text="已收到" inactive-text="未收到" />
        </el-form-item>
        <el-form-item label="收卡日期">
          <el-date-picker v-model="receivedForm.date" type="date" value-format="YYYY-MM-DD"
                          style="width: 100%" :disabled="!receivedForm.received" />
        </el-form-item>
        <el-form-item label="收卡方式">
          <el-select v-model="receivedForm.via" clearable style="width: 100%" :disabled="!receivedForm.received">
            <el-option v-for="v in QSL_VIAS" :key="v.value" :label="v.label" :value="v.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="receivedDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="receivedSaving" @click="saveReceived">保存</el-button>
      </template>
    </el-dialog>

    <!-- 签收确认链接：与通联确认链接同一种窗口，只是生成卡片签收页链接 -->
    <el-dialog v-model="sendSignVisible" title="签收确认链接" width="500px" destroy-on-close>
      <div class="sign-link-box">
        <el-radio-group v-if="cardMpImage" v-model="cardQrMode" size="small" class="sign-qr-switch print-hide">
          <el-radio-button value="mp">小程序码</el-radio-button>
          <el-radio-button value="web">网页二维码</el-radio-button>
        </el-radio-group>
        <img v-if="cardQrMode === 'mp' && cardMpImage" :src="cardMpImage" alt="卡片签收小程序码" class="sign-qr" />
        <img v-else-if="cardSignImage" :src="cardSignImage" alt="卡片签收二维码" class="sign-qr" />
        <p v-if="cardQrMode !== 'mp'" class="mono sign-url">{{ cardSignUrl }}</p>
      </div>
      <p class="muted" style="margin: 0 0 12px">
        对方打开链接即可确认收到卡片。
      </p>
      <el-form label-width="88px" @submit.prevent>
        <el-form-item label="对方呼号">
          <span class="mono">{{ sendSignRow?.contactCallsign || '—' }}</span>
        </el-form-item>
        <el-form-item label="对方邮箱">
          <el-input v-model="sendSignForm.email" class="mono" placeholder="om@example.com"
                    @keyup.enter="doSendSign" />
        </el-form-item>
        <el-form-item label="邮件语言">
          <el-select v-model="sendSignLang" style="width: 180px">
            <el-option label="中文" value="zh" />
            <el-option label="English" value="en" />
          </el-select>
        </el-form-item>
        <el-form-item label="附言">
          <el-input v-model="sendSignForm.note" type="textarea" :rows="2" maxlength="300"
                    placeholder="可选，会附在邮件正文开头" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="copyCardSignLink">复制链接</el-button>
        <el-button :disabled="!cardPrintImage" @click="printCardQr">{{ cardPrintLabel }}</el-button>
        <el-button :loading="sendSignLoading" @click="doSendSign">发送到邮箱</el-button>
        <el-button type="primary" @click="sendSignVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 仅打印时显示的签收二维码纸张：配置小程序后可直接打印小程序码，否则打印网页二维码 -->
    <div v-if="sendSignVisible && cardPrintImage" class="print-area qr-print-sheet">
      <img :src="cardPrintImage" alt="卡片签收二维码" class="qr-print-img" />
      <p class="qr-print-title mono">{{ sendSignRow?.contactCallsign || '—' }} · {{ sendSignRow?.qslNo || '' }}</p>
      <p v-if="cardQrMode === 'mp'" class="qr-print-mode">微信小程序扫码签收</p>
      <p v-else class="qr-print-url mono">{{ cardSignUrl }}</p>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Refresh, Picture, UploadFilled, Edit, Delete, CircleCheck, Promotion, Postcard } from '@element-plus/icons-vue'
import CountryTag from '@/components/CountryTag.vue'
import { isMiniProgramEnabled, fetchMiniProgramCode } from '@/utils/miniprogram'
import api from '@/api'
import { useAppStore } from '@/store/app'
import { useAuthStore } from '@/store/auth'
import { utcToLocal } from '@/utils/format'
import { subdivisionName } from '@/utils/dxcc'
import QRCode from 'qrcode'

const { t, locale } = useI18n()
const app = useAppStore()
const auth = useAuthStore()

const tab = ref('cards')
const logbook = computed(() => app.currentLogbook)
const canWrite = computed(() => app.canWrite)

const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const filters = reactive({ direction: 'OUT', status: '', keyword: '' })

const exchanges = ref([])
const loadingExchange = ref(false)
const exchangeError = ref(false)
const exchangeKeyword = ref('')
const exchangePage = ref(1)
const exchangeSize = ref(20)
const exchangeTotal = ref(0)

const receivedRows = ref([])
const loadingReceived = ref(false)
const receivedPage = ref(1)
const receivedSize = ref(20)
const receivedTotal = ref(0)
const receivedStats = reactive({ total: 0, received: 0, pending: 0 })
const receivedFilters = reactive({ status: '', keyword: '' })
const receivedDialogVisible = ref(false)
const receivedSaving = ref(false)
const receivedForm = reactive({ id: null, callsign: '', received: false, date: '', via: '' })
const receivedDialogTitle = ref('编辑收卡信息')
const receivedCardVisible = ref(false)
const receivedCardSaving = ref(false)

const receivedCardForm = reactive({ id: null, callsign: '', date: '', qslVia: 'E', note: '',
  cardType: 'PHYSICAL', imageCode: '', eqslTemplateId: null, imageUrl: '' })

const editorVisible = ref(false)
const saving = ref(false)
const form = reactive(blankForm())
const selectedRows = ref([])
const bulkVisible = ref(false)
const bulkSaving = ref(false)
const bulkForm = reactive({ action: 'SENT', mailWay: '', mailNo: '', imageCode: '' })
const bulkNeedsNo = computed(() => ['CN_POST_REGISTERED', 'COURIER'].includes(bulkForm.mailWay))
const qslImages = ref([])
const imageKeyword = ref('')
const imageManagerVisible = ref(false)
const imageFormVisible = ref(false)
const savingImage = ref(false)
const uploadingImage = ref(false)
const imageForm = reactive({ id: null, code: '', name: '', imageUrl: '', note: '' })
const imageByCode = computed(() => Object.fromEntries((qslImages.value || []).map((i) => [i.code, i])))
const eqslTemplates = ref([])
const validEqslTemplates = computed(() => eqslTemplates.value.filter((t) => !!t.backgroundUrl))
const qsoHideCardSent = ref(true)
const lastQsoKeyword = ref('')
const faceIssues = ref([])
const faceIssueLoading = ref(false)
const faceIssueFilter = ref('ALL')
const faceRepairingId = ref(null)
const faceUploadingId = ref(null)
const faceMigrating = ref(false)
const filteredFaceIssues = computed(() => faceIssueFilter.value === 'ALL'
  ? faceIssues.value : faceIssues.value.filter((r) => r.faceState === faceIssueFilter.value))
const receivedFaceUrl = computed(() => {
  if (receivedCardForm.cardType === 'PHYSICAL') {
    return qslImages.value.find((i) => i.code === receivedCardForm.imageCode)?.imageUrl || ''
  }
  const t = eqslTemplates.value.find((x) => x.id === receivedCardForm.eqslTemplateId)
  return t?.backgroundUrl || receivedCardForm.imageUrl || ''
})
function cardImageUrl(row) {
  return imageByCode.value[row?.imageCode]?.imageUrl || row?.imageUrl || ''
}
function rowTime(row) {
  return row?.qso?.qsoTimeUtc || row?.sentAt || row?.receivedAt || row?.createdAt || null
}
function shortTime(v) {
  const s = utcToLocal(v)
  return s && s.length >= 16 ? s.slice(5, 16) : s
}
function rstText(qso) {
  if (!qso || (!qso.rstSent && !qso.rstRecv)) return '—'
  return `${qso.rstSent || '—'} / ${qso.rstRecv || '—'}`
}
function qthText(qso) {
  return qso?.grid || qso?.qth || '—'
}
function subdivisionText(qso) {
  return subdivisionName(qso, locale.value)
}
function openReceivedDetail(row) {
  if (row?.kind === 'CARD') openReceivedCard(row)
  else openReceived(row)
}
const selectedImageUrl = computed(() => {
  if (form.cardType === 'ELECTRONIC') {
    return eqslTemplates.value.find((t) => t.id === form.eqslTemplateId)?.backgroundUrl || form.imageUrl || ''
  }
  const img = qslImages.value.find((i) => i.code === form.imageCode)
  return img?.imageUrl || form.imageUrl || ''
})
const qsoOptions = ref([])
const searchingQso = ref(false)

// 状态机按方向区分（对齐 ADIF 的 QSL_SENT / QSL_RCVD 取值，并保留老版本的收发语义）
const OUT_STATUS = [
  { label: '待寄出 (PENDING)', value: 'PENDING' },
  { label: '已排期 (QUEUED)', value: 'QUEUED' },
  { label: '已寄出 (SENT)', value: 'SENT' },
  { label: '对方已签收 (SIGNED)', value: 'SIGNED' },
  { label: '无需寄出 (IGNORED)', value: 'IGNORED' },
  { label: '已取消 (CANCELLED)', value: 'CANCELLED' }
]
const IN_STATUS = [
  { label: '等待来卡 (EXPECTED)', value: 'EXPECTED' },
  { label: '已索卡 (REQUESTED)', value: 'REQUESTED' },
  { label: '已收到 (RECEIVED)', value: 'RECEIVED' },
  { label: '已取消 (CANCELLED)', value: 'CANCELLED' }
]
// 邮寄方式只描述「怎么寄」：中国邮政平信 / 挂号信 / 其他快递。
// 卡片局、直邮、面交属于「寄卡方式」（ADIF QSL_VIA）；面交在 ADIF 中没有独立值，
// 内部用 H 记录，导出 ADIF 时按 Direct(D) 输出。
const MAIL_WAYS = [
  { label: '中国邮政平信', value: 'CN_POST_ORDINARY' },
  { label: '中国邮政挂号信', value: 'CN_POST_REGISTERED' },
  { label: '其他快递', value: 'COURIER' },
  { label: '面交', value: 'HAND' }
]
const QSL_VIAS = [
  { label: '卡片局', value: 'B' },
  { label: '直邮', value: 'D' },
  { label: '电子', value: 'E' },
  { label: '管理员', value: 'M' }
]
const MAIL_WAY_TEXT = Object.fromEntries(MAIL_WAYS.map((w) => [w.value, w.label]))
// 兼容历史数据里的单字母/中文
const MAIL_ALIAS = { B: 'BUREAU', D: 'DIRECT', E: 'ELECTRONIC', M: 'BUREAU', EQSL: 'ELECTRONIC' }
const MAIL_LEGACY_TEXT = { DIRECT: '直邮（未细分）', ELECTRONIC: '电子（历史）', BUREAU: '卡片局', HAND: '面交' }
const MAIL_WAY_TYPE = {
  CN_POST_ORDINARY: 'info', CN_POST_REGISTERED: 'warning', BUREAU: '',
  COURIER: 'danger', DIRECT: 'success', ELECTRONIC: 'info', HAND: 'info'
}
const mailWayText = (v) => (v ? (MAIL_WAY_TEXT[MAIL_ALIAS[v] || v] || MAIL_LEGACY_TEXT[MAIL_ALIAS[v] || v] || v) : '—')
const mailWayType = (v) => MAIL_WAY_TYPE[MAIL_ALIAS[v] || v] || 'info'
const isRegistered = computed(() => isDirect.value && (MAIL_ALIAS[form.mailWay] || form.mailWay) === 'CN_POST_REGISTERED')
const isCourier = computed(() => isDirect.value && (MAIL_ALIAS[form.mailWay] || form.mailWay) === 'COURIER')
const isDirect = computed(() => form.qslVia === 'D')
const isHand = computed(() => form.mailWay === 'HAND')
function onViaChange(v) {
  if (v !== 'D') {
    form.mailWay = null
    form.mailNo = ''
  } else if (!form.mailWay) {
    form.mailWay = 'CN_POST_ORDINARY'
  }
}

const statusOptions = computed(() => (filters.direction === 'IN' ? IN_STATUS : OUT_STATUS))
const formStatusOptions = computed(() => (form.direction === 'IN' ? IN_STATUS : OUT_STATUS))

/** 方向切换时把状态重置为该方向的初始态，避免出现「来卡已寄出」 */
function onDirectionChange(dir) {
  form.status = dir === 'IN' ? 'EXPECTED' : 'PENDING'
}

/** 筛选条件里切换方向后，清掉不属于该方向的状态值 */
function onFilterDirectionChange() {
  filters.status = ''
  search()
}

/** 一键列出「寄出卡里对方还没签收的」——就是对账时要知道的那批人 */
function showOutNotSigned() {
  filters.direction = 'OUT'
  filters.status = 'SENT'
  filters.keyword = ''
  page.value = 1
  load()
}

const STATUS_TEXT = {
  PENDING: '待寄出', QUEUED: '已排期', SENT: '已寄出', SIGNED: '对方已签收',
  IGNORED: '无需寄', EXPECTED: '等待来卡', REQUESTED: '已索卡',
  RECEIVED: '已收到', CANCELLED: '已取消'
}
const STATUS_TYPE = {
  PENDING: 'info', QUEUED: 'warning', SENT: 'warning', SIGNED: 'success',
  IGNORED: 'info', EXPECTED: 'info', REQUESTED: 'primary',
  RECEIVED: 'primary', CANCELLED: 'danger'
}
const statusText = (s) => STATUS_TEXT[s] || s || '—'
const viaText = (v) => (v ? (VIA_TEXT[v] || v) : '—')
const statusType = (s) => STATUS_TYPE[s] || 'info'

/** ADIF QSL_SENT_VIA / QSL_RCVD_VIA */
const VIA_TEXT = { B: '卡片局', D: '直邮', H: '面交', E: '电子', M: '管理员' }

function blankForm() {
  return {
    id: null, qsoId: null, qsoIds: [], direction: 'OUT', status: 'PENDING', contactCallsign: '',
    mailWay: 'CN_POST_ORDINARY', mailNo: '', trackingNo: '', imageCode: '', imageUrl: '', note: '',
    qslVia: 'D', cardType: 'PHYSICAL', eqslTemplateId: null
  }
}

onMounted(async () => {
  if (!app.logbooks.length) await app.loadLogbooks()
  await load()
  await loadImages()
  await loadEqslTemplates()
  if (tab.value === 'exchange') await loadExchange()
  if (tab.value === 'faces') await loadFaceIssues()
})

watch(() => app.currentLogbook?.id, () => {
  page.value = 1
  load()
  if (tab.value === 'exchange') loadExchange()
  if (tab.value === 'received') loadReceived()
  if (tab.value === 'faces') loadFaceIssues()
})

watch(tab, (v) => {
  if (v === 'exchange') loadExchange()
  if (v === 'received') loadReceived()
  if (v === 'faces') loadFaceIssues()
})

async function load() {
  if (!logbook.value) return
  loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filters.direction) params.direction = filters.direction
    if (filters.status) params.status = filters.status
    if (filters.keyword) params.keyword = filters.keyword
    const data = await api.get(`/logbooks/${logbook.value.id}/qsl`, { params })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function reset() {
  Object.assign(filters, { direction: 'OUT', status: '', keyword: '' })
  search()
}

async function loadExchange() {
  if (!logbook.value?.id) return
  loadingExchange.value = true
  exchangeError.value = false
  try {
    const params = { page: exchangePage.value, size: exchangeSize.value }
    if (exchangeKeyword.value) params.keyword = exchangeKeyword.value
    const data = await api.get(`/logbooks/${logbook.value.id}/card-exchange`, { params })
    exchanges.value = Array.isArray(data?.records) ? data.records : []
    exchangeTotal.value = data?.total || 0
  } catch (e) {
    exchangeError.value = true
    exchanges.value = []
    exchangeTotal.value = 0
    if (!e?._notified) ElMessage.error(e?.message || '收发往来账加载失败')
  } finally {
    loadingExchange.value = false
  }
}

function searchExchange() {
  exchangePage.value = 1
  loadExchange()
}

async function loadReceived() {
  if (!logbook.value?.id) return
  loadingReceived.value = true
  try {
    const params = { page: receivedPage.value, size: receivedSize.value }
    if (receivedFilters.status) params.status = receivedFilters.status
    if (receivedFilters.keyword) params.keyword = receivedFilters.keyword
    const data = await api.get(`/logbooks/${logbook.value.id}/qsl-received`, { params })
    receivedRows.value = data?.records || []
    receivedTotal.value = data?.total || 0
    Object.assign(receivedStats, data?.stats || { total: 0, received: 0, pending: 0 })
  } finally {
    loadingReceived.value = false
  }
}

function searchReceived() {
  receivedPage.value = 1
  loadReceived()
}


async function openReceivedCard(row) {
  await loadEqslTemplates()
  await loadImages()
  const electronic = row ? (!row.imageCode && (!!row.imageUrl || row.qslVia === 'E'
    || !!(row.eqslTemplateId) || (row.note || '').includes('电子 QSL'))) : false
  Object.assign(receivedCardForm, {
    id: row?.id || null,
    callsign: row?.contactCallsign || row?.callsign || '',
    date: row?.receivedAt ? String(row.receivedAt).slice(0, 10)
      : (row?.qslRcvdDate ? String(row.qslRcvdDate).slice(0, 10) : ''),
    qslVia: row?.qslVia || row?.qslRcvdVia || 'E',
    note: row?.note || row?.remark || '',
    cardType: electronic ? 'ELECTRONIC' : 'PHYSICAL',
    imageCode: row?.imageCode || '',
    eqslTemplateId: row?.eqslTemplateId || null,
    imageUrl: row?.imageUrl || ''
  })
  receivedCardVisible.value = true
}

async function saveReceivedCard() {
  if (!logbook.value?.id) return
  const callsign = (receivedCardForm.callsign || '').trim().toUpperCase()
  if (!callsign) { ElMessage.warning('请填写对方呼号'); return }
  if (receivedCardForm.cardType === 'PHYSICAL' && !receivedCardForm.imageCode) {
    ElMessage.warning('实体卡必须选择卡片图片库中的卡面')
    return
  }
  if (receivedCardForm.cardType === 'ELECTRONIC' && !receivedCardForm.eqslTemplateId
      && !(receivedCardForm.id && receivedCardForm.imageUrl)) {
    ElMessage.warning('电子卡需要邮件模板背景图，请先到「电子 QSL → 图片模板」上传背景照片')
    return
  }
  const facePayload = receivedCardForm.cardType === 'PHYSICAL'
    ? { cardType: 'PHYSICAL', imageCode: receivedCardForm.imageCode }
    : { cardType: 'ELECTRONIC', eqslTemplateId: receivedCardForm.eqslTemplateId || null,
        imageUrl: receivedCardForm.eqslTemplateId ? null : (receivedCardForm.imageUrl || null) }
  receivedCardSaving.value = true
  try {
    const body = {
      logbookId: logbook.value.id,
      direction: 'IN',
      status: 'RECEIVED',
      contactCallsign: callsign,
      qslVia: receivedCardForm.qslVia || null,
      receivedDate: receivedCardForm.date || null,
      note: receivedCardForm.note || null,
      ...facePayload
    }
    if (receivedCardForm.id) {
      await api.post(`/qsl/${receivedCardForm.id}/action`, {
        status: 'RECEIVED', qslVia: body.qslVia, note: body.note, ...facePayload
      })
    } else {
      await api.post('/qsl', body)
    }
    ElMessage.success('来卡已记录')
    receivedCardVisible.value = false
    await loadReceived()
  } finally {
    receivedCardSaving.value = false
  }
}

async function removeUnboundCard(row) {
  try {
    await ElMessageBox.confirm(`删除 ${row.contactCallsign} 的来卡记录？`, '删除确认', { type: 'warning' })
  } catch { return }
  await api.delete(`/qsl/${row.id}`)
  ElMessage.success('已删除')
  await loadReceived()
}

async function undoReceived(row) {
  try {
    await ElMessageBox.confirm(`撤销 ${row.callsign} 的收卡记录？收卡日期和方式会一起清空。`,
      '撤销收到', { type: 'warning' })
    await api.put(`/qso/${row.id}/qsl-received`, { received: false, date: null, via: null })
    ElMessage.success('已撤销收到')
    await loadReceived()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    if (!e?._notified) ElMessage.error(e?.message || '操作失败')
  }
}

function openReceived(row, markReceived = false) {
  const today = new Date().toISOString().slice(0, 10)
  Object.assign(receivedForm, {
    id: row.id,
    callsign: row.callsign,
    received: markReceived ? true : !!row.received,
    date: markReceived ? today : (row.qslRcvdDate || ''),
    via: row.qslRcvdVia || ''
  })
  receivedDialogTitle.value = markReceived ? '标记收到 QSL 卡片' : '编辑收卡信息'
  receivedDialogVisible.value = true
}

async function saveReceived() {
  if (receivedForm.received && !receivedForm.via) {
    ElMessage.warning('请选择收卡方式')
    return
  }
  receivedSaving.value = true
  try {
    await api.put(`/qso/${receivedForm.id}/qsl-received`, {
      received: receivedForm.received,
      date: receivedForm.date || null,
      via: receivedForm.via || null
    })
    ElMessage.success('已保存')
    receivedDialogVisible.value = false
    await loadReceived()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '保存失败')
  } finally {
    receivedSaving.value = false
  }
}

async function loadImages() {
  try {
    qslImages.value = await api.get('/qsl-images', {
      params: imageKeyword.value ? { keyword: imageKeyword.value } : {}
    }) || []
  } catch {
    /* 图片库加载失败不影响手工记卡 */
  }
}

async function loadEqslTemplates() {
  try {
    eqslTemplates.value = await api.get('/qsl-email/templates') || []
  } catch {
    eqslTemplates.value = []
  }
}

function onReceivedCardTypeChange(type) {
  if (type === 'PHYSICAL') {
    receivedCardForm.eqslTemplateId = null
  } else {
    receivedCardForm.imageCode = ''
    if (!receivedCardForm.eqslTemplateId && validEqslTemplates.value.length) {
      receivedCardForm.eqslTemplateId = validEqslTemplates.value[0].id
      receivedCardForm.imageUrl = validEqslTemplates.value[0].backgroundUrl || ''
    }
  }
}

function onReceivedTemplateChange() {
  const t = eqslTemplates.value.find((x) => x.id === receivedCardForm.eqslTemplateId)
  receivedCardForm.imageUrl = t?.backgroundUrl || ''
}

async function loadFaceIssues() {
  if (!auth.isAdmin) return
  faceIssueLoading.value = true
  try {
    faceIssues.value = (await api.get('/qsl/face-issues').catch(() => [])) || []
    await loadImages()
    await loadEqslTemplates()
    for (const row of faceIssues.value) {
      const electronic = !row.imageCode && (row.qslVia === 'E' || !!(row.note || '').includes('电子 QSL'))
      row.cardType = electronic ? 'ELECTRONIC' : 'PHYSICAL'
      row.repairImageCode = null
      row.repairTemplateId = eqslTemplates.value.find((t) => t.backgroundUrl && t.backgroundUrl === row.imageUrl)?.id || null
    }
  } finally {
    faceIssueLoading.value = false
  }
}

async function repairFaceIssue(row) {
  if (row.cardType === 'PHYSICAL' && !row.repairImageCode) {
    ElMessage.warning('请选择卡片图片库中有效的卡面')
    return
  }
  if (row.cardType === 'ELECTRONIC' && !row.repairTemplateId && !row.imageUrl) {
    ElMessage.warning('请选择带背景图的电子 QSL 模板，或重新上传卡面')
    return
  }
  faceRepairingId.value = row.id
  try {
    await api.post(`/qsl/${row.id}/face`, row.cardType === 'PHYSICAL'
      ? { cardType: 'PHYSICAL', imageCode: row.repairImageCode }
      : { cardType: 'ELECTRONIC', eqslTemplateId: row.repairTemplateId || null,
          imageUrl: row.repairTemplateId ? null : row.imageUrl })
    ElMessage.success('卡面已修复')
    await loadFaceIssues()
    await load()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '修复失败')
  } finally {
    faceRepairingId.value = null
  }
}

async function uploadFaceIssue(row, file) {
  const raw = file?.raw || file
  if (!raw) return
  faceUploadingId.value = row.id
  try {
    const fd = new FormData()
    fd.append('file', raw)
    await api.post(`/qsl/${row.id}/face/upload`, fd, { headers: { 'Content-Type': 'multipart/form-data' } })
    ElMessage.success('卡面已重新上传')
    await loadFaceIssues()
    await load()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '上传失败')
  } finally {
    faceUploadingId.value = null
  }
}

async function migrateLegacyFaces() {
  faceMigrating.value = true
  try {
    const r = await api.post('/admin/qsl-face/migrate-legacy')
    ElMessage.success(`遗留外链迁移完成：成功 ${r.migrated || 0}，失败 ${r.failed || 0}`)
    await loadFaceIssues()
    await loadImages()
    await load()
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '迁移失败')
  } finally {
    faceMigrating.value = false
  }
}

function editSelectedImage() {
  const img = qslImages.value.find((i) => i.code === form.imageCode)
  if (!img) {
    ElMessage.warning('请先选择卡片图片')
    return
  }
  openImageForm(img)
}

function openImageManager() {
  imageManagerVisible.value = true
  loadImages()
}

function openImageForm(row) {
  Object.assign(imageForm, row
    ? { id: row.id, code: row.code, name: row.name || '', imageUrl: row.imageUrl || '', note: row.note || '' }
    : { id: null, code: '', name: '', imageUrl: '', note: '' })
  imageFormVisible.value = true
}

async function onPickImageFile(file) {
  const raw = file?.raw || file
  if (!raw) return
  uploadingImage.value = true
  try {
    const fd = new FormData()
    fd.append('file', raw)
    const url = await api.post('/qsl-images/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    imageForm.imageUrl = typeof url === 'string' ? url : (url?.url || '')
    if (!imageForm.name) imageForm.name = raw.name?.replace(/\.[^.]+$/, '') || ''
    ElMessage.success('图片已上传，请填写自定义名称后点「保存」')
  } catch (e) {
    ElMessage.error(e?.message || '图片上传失败')
  } finally {
    uploadingImage.value = false
  }
}

async function saveImage() {
  if (!imageForm.name.trim() || !imageForm.imageUrl.trim()) {
    ElMessage.warning('名称和图片地址都不能为空')
    return
  }
  savingImage.value = true
  try {
  const body = {
    name: imageForm.name.trim(),
    imageUrl: imageForm.imageUrl.trim(),
      note: imageForm.note || ''
    }
    if (imageForm.id) await api.put(`/qsl-images/${imageForm.id}`, body)
    else await api.post('/qsl-images', body)
    ElMessage.success('卡片图片已保存')
    imageFormVisible.value = false
    await loadImages()
  } finally {
    savingImage.value = false
  }
}

async function removeImage(row) {
  try {
    await ElMessageBox.confirm(`删除卡片图片「${row.code}」？`, '提示', { type: 'warning' })
    await api.delete(`/qsl-images/${row.id}`)
    ElMessage.success('已删除')
    await loadImages()
  } catch { /* 用户取消 */ }
}

function onSelection(rows) {
  selectedRows.value = rows || []
}

function openBulk() {
  if (!selectedRows.value.length) {
    ElMessage.warning('请先勾选卡片')
    return
  }
  Object.assign(bulkForm, { action: 'SENT', mailWay: '', mailNo: '', imageCode: '' })
  bulkVisible.value = true
}

async function submitBulk() {
  bulkSaving.value = true
  try {
    const r = await api.post('/qsl/bulk', {
      ids: selectedRows.value.map((x) => x.id),
      status: bulkForm.action || null,
      mailWay: bulkForm.mailWay || null,
      mailNo: bulkForm.mailNo || null,
      imageCode: bulkForm.imageCode || null
    })
    const updated = r?.updated ?? 0
    const failed = r?.failed ?? 0
    ElMessage.success(`已处理 ${updated} 张${failed ? `，失败 ${failed} 张` : ''}`)
    if (failed && r?.errors?.length) {
      ElMessage.warning(r.errors.slice(0, 3).join('；'))
    }
    bulkVisible.value = false
    selectedRows.value = []
    await load()
  } finally {
    bulkSaving.value = false
  }
}

function openIncomingCard() {
  Object.assign(form, blankForm(), {
    direction: 'IN',
    status: 'RECEIVED',
    qslVia: 'E',
    mailWay: null,
    contactCallsign: '',
    qsoId: null
  })
  qsoOptions.value = []
  editorVisible.value = true
}

function onCardTypeChange(type) {
  if (type === 'PHYSICAL') {
    form.eqslTemplateId = null
  } else {
    form.imageCode = ''
    if (!form.eqslTemplateId && validEqslTemplates.value.length) {
      form.eqslTemplateId = validEqslTemplates.value[0].id
      form.imageUrl = validEqslTemplates.value[0].backgroundUrl || ''
    }
  }
}

function onTemplateChange() {
  const t = eqslTemplates.value.find((x) => x.id === form.eqslTemplateId)
  form.imageUrl = t?.backgroundUrl || ''
}

function onQsoFilterChange() {
  searchQso(lastQsoKeyword.value)
}

async function openCreate() {
  await loadEqslTemplates()
  Object.assign(form, blankForm())
  qsoHideCardSent.value = true
  qsoOptions.value = []
  qsoHideCardSent.value = true
  lastQsoKeyword.value = ''
  editorVisible.value = true
  await searchQso('')
}

async function openEdit(row) {
  await loadEqslTemplates()
  const isElectronic = !row.imageCode && (!!row.imageUrl || row.qslVia === 'E'
    || !!row.eqslTemplateId || (row.note || '').includes('电子 QSL'))
  const matched = eqslTemplates.value.find((t) => t.backgroundUrl && t.backgroundUrl === row.imageUrl)
  Object.assign(form, {
    ...blankForm(),
    ...row,
    qsoIds: row.qsoIds?.length ? [...row.qsoIds] : (row.qsoId ? [row.qsoId] : []),
    imageCode: row.imageCode || '',
    imageUrl: row.imageUrl || '',
    note: row.note || '',
    cardType: isElectronic ? 'ELECTRONIC' : 'PHYSICAL',
    eqslTemplateId: row.eqslTemplateId || matched?.id || null
  })
  // 兼容历史：「卡片局 / 面交」曾被写在 mailWay 里
  if (row.mailWay === 'BUREAU') {
    form.qslVia = 'B'
    form.mailWay = null
  } else if (row.mailWay === 'HAND') {
    form.qslVia = 'D'
    form.mailWay = 'HAND'
  } else if (row.mailWay === 'DIRECT') {
    form.qslVia = 'D'
    form.mailWay = 'CN_POST_ORDINARY'
  }
  qsoOptions.value = []
  qsoHideCardSent.value = true
  lastQsoKeyword.value = ''
  const ids = form.qsoIds.length ? form.qsoIds : (row.qsoId ? [row.qsoId] : [])
  for (const id of ids) {
    try {
      const q = await api.get(`/qso/${id}`)
      if (q?.id) qsoOptions.value.push(q)
    } catch { /* 关联的 QSO 可能已删除，保留空列表 */ }
  }
  editorVisible.value = true
}

async function searchQso(keyword) {
  if (!logbook.value) return
  lastQsoKeyword.value = keyword || ''
  searchingQso.value = true
  try {
    const selected = qsoOptions.value.filter((q) => (form.qsoIds || []).includes(q.id))
    const records = await api.get(`/logbooks/${logbook.value.id}/qso`, {
      params: { keyword: keyword || '', size: 20, hideCardSent: qsoHideCardSent.value }
    }).then((d) => d.records || [])
    const map = new Map(selected.map((q) => [q.id, q]))
    for (const q of records) map.set(q.id, q)
    qsoOptions.value = [...map.values()]
  } finally {
    searchingQso.value = false
  }
}

async function save() {
  if (!logbook.value) return
  if (!form.qsoIds?.length && !(form.contactCallsign || '').trim()) {
    ElMessage.warning(form.direction === 'IN' ? '请填写来卡对方呼号' : '请关联 QSO 或填写对方呼号')
    return
  }
  if (form.cardType === 'PHYSICAL' && !form.imageCode) {
    ElMessage.warning('实体卡必须选择卡片图片库中的卡面')
    return
  }
  if (form.cardType === 'ELECTRONIC' && !form.eqslTemplateId && !(form.id && form.imageUrl)) {
    ElMessage.warning('电子卡需要邮件模板背景图，请先到「电子 QSL → 图片模板」上传背景照片并选择模板')
    return
  }
  const facePayload = form.cardType === 'PHYSICAL'
    ? { cardType: 'PHYSICAL', imageCode: form.imageCode }
    : { cardType: 'ELECTRONIC', eqslTemplateId: form.eqslTemplateId || null,
        imageUrl: form.eqslTemplateId ? null : (form.imageUrl || null) }
  saving.value = true
  try {
    if (form.id) {
      await api.post(`/qsl/${form.id}/action`, {
        status: form.status,
        mailWay: form.mailWay,
        mailNo: form.mailNo,
        trackingNo: form.trackingNo,
        qslVia: form.qslVia || null,
        qsoIds: form.qsoIds || [],
        note: form.note || null,
        ...facePayload
      })
      ElMessage.success('已更新')
    } else {
      await api.post('/qsl', {
        logbookId: logbook.value.id,
        qsoId: form.qsoIds?.[0] || null,
        qsoIds: form.qsoIds || [],
        direction: form.direction,
        status: form.status,
        contactCallsign: form.contactCallsign || null,
        mailWay: form.mailWay || null,
        mailNo: (isRegistered.value || isCourier.value) ? (form.mailNo || null) : null,
        trackingNo: null,
        note: form.note || null,
        qslVia: form.qslVia || null,
        ...facePayload
      })
      ElMessage.success('卡片已创建')
    }
    editorVisible.value = false
    if (form.direction === 'IN' && !form.id) {
      filters.direction = 'IN'
      filters.status = ''
    }
    await load()
  } finally {
    saving.value = false
  }
}

async function act(row, status) {
  await api.post(`/qsl/${row.id}/action`, { status })
  ElMessage.success('状态已更新')
  await load()
}

/** 每行唯一的主操作按钮（其余收进「更多」菜单，避免操作列占满表格）。 */
function primaryAction(row) {
  if (row.direction === 'OUT') {
    if (['PENDING', 'QUEUED'].includes(row.status)) {
      return { label: '标记寄出', status: 'SENT', type: 'primary', icon: Promotion }
    }
    if (row.status === 'SENT') {
      return { label: '对方已签收', status: 'SIGNED', type: 'success', icon: CircleCheck }
    }
    return null
  }
  if (row.status === 'EXPECTED') {
    return { label: '已索卡', status: 'REQUESTED', type: 'primary', icon: Postcard }
  }
  if (row.status === 'REQUESTED') {
    return { label: '标记收到', status: 'RECEIVED', type: 'success', icon: CircleCheck }
  }
  return null
}

function onRowCommand(cmd, row) {
  if (cmd === 'queue') return act(row, 'QUEUED')
  if (cmd === 'ignore') return act(row, 'IGNORED')
  if (cmd === 'send-sign') return openSendSign(row)
  if (cmd === 'edit') return openEdit(row)
  if (cmd === 'remove') return remove(row)
}

// ---------- 发送卡片签收链接 ----------
const sendSignVisible = ref(false)
const sendSignRow = ref(null)
const sendSignLoading = ref(false)
const sendSignForm = reactive({ email: '', note: '' })
const cardSignUrl = ref('')
const cardSignImage = ref('')
const cardQrMode = ref('web')
const cardMpImage = ref('')
const cardPrintImage = computed(() => (cardQrMode.value === 'mp' && cardMpImage.value ? cardMpImage.value : cardSignImage.value))
const cardPrintLabel = computed(() => (cardQrMode.value === 'mp' && cardMpImage.value ? '打印小程序码' : '打印网页二维码'))
const sendSignLang = ref('zh')

async function openSendSign(row) {
  sendSignRow.value = row
  sendSignForm.email = ''
  sendSignForm.note = ''
  cardQrMode.value = 'web'
  cardMpImage.value = ''
  try {
    const link = await api.get(`/qsl/${row.id}/public-link`)
    cardSignUrl.value = link.signUrl
    cardSignImage.value = await QRCode.toDataURL(link.signUrl, { width: 320, margin: 1 })
  } catch (e) {
    if (!e?._notified) ElMessage.error(e?.message || '生成签收链接失败')
    return
  }
  if (await isMiniProgramEnabled()) {
    const mp = await fetchMiniProgramCode(`/qsl/${row.id}/miniprogram-code`)
    if (mp) {
      cardMpImage.value = mp
      cardQrMode.value = 'mp'
    }
  }
  sendSignVisible.value = true
  // QSO 上记过对方邮箱的话直接带入
  if (row.qsoId) {
    try {
      const q = await api.get(`/qso/${row.qsoId}`)
      sendSignForm.email = q?.email || ''
    } catch { /* 拿不到就留空让用户填 */ }
  }
}

function printCardQr() {
  window.print()
}

async function doSendSign() {
  if (!sendSignForm.email.trim()) {
    ElMessage.warning('请先填写对方邮箱')
    return
  }
  sendSignLoading.value = true
  try {
    const res = await api.post(`/qsl/${sendSignRow.value.id}/send-sign-link`, {
      email: sendSignForm.email.trim(),
      note: sendSignForm.note.trim() || undefined,
      lang: sendSignLang.value
    })
    ElMessage.success('签收链接已发送到 ' + (res?.to || sendSignForm.email))
    sendSignVisible.value = false
  } catch (e) {
    /* 拦截器已提示：未配置 SMTP 时会提示去系统管理里配 */
  } finally {
    sendSignLoading.value = false
  }
}

async function remove(row) {
  await ElMessageBox.confirm(`删除卡片 ${row.qslNo}？`, '删除确认', { type: 'warning' })
  await api.delete(`/qsl/${row.id}`)
  ElMessage.success('已删除')
  await load()
}
</script>

<style scoped>
.upload-box { display: flex; flex-direction: column; align-items: center; gap: 4px; color: #64748b; font-size: 12px; padding: 6px; }

.filter-panel {
  margin-bottom: 14px;
}
.warn {
  color: var(--el-color-warning);
}
.ok-text { color: #16a34a; }
.table-panel {
  overflow-x: auto;
}
.qsl-desktop-table { font-size: 13px; }
.qsl-desktop-table :deep(.el-table__header th .cell),
.qsl-desktop-table :deep(.el-table__body td .cell) {
  white-space: nowrap;
}
.qsl-desktop-table :deep(.el-table__header th .cell),
.qsl-desktop-table :deep(.el-table__body td:not(.el-table-fixed-column--right) .cell) {
  padding-left: 8px;
  padding-right: 8px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 14px 16px;
  border-top: 1px solid var(--line);
}
.strong {
  font-weight: 650;
}
.call { font-weight: 650; }
.qth-text { font-size: 12px; white-space: nowrap; }
.mode-text { margin-left: 4px; font-size: 12px; color: #475569; }
.region-text { font-size: 12px; }
.status-stack { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; line-height: 1.2; }
.time-mini { font-size: 11px; white-space: nowrap; }
.small { font-size: 12px; }
.nowrap { white-space: nowrap; }
.call-cell {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}
.qso-count {
  display: inline-flex;
  align-items: center;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: #eef2f8;
  color: #64748b;
  font-size: 11px;
  font-weight: 600;
}
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex-wrap: nowrap;
  white-space: nowrap;
}
.row-actions .el-button + .el-button { margin-left: 0; }
.op-done-circle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  border: 1px solid #bbf7d0;
  background: #f0fdf4;
  color: #16a34a;
  font-size: 15px;
  flex: none;
}
.face-thumb {
  width: 36px;
  height: 24px;
  border-radius: 4px;
  flex: none;
  cursor: zoom-in;
}

/* 手机端卡片流：默认隐藏，≤640px 代替宽表格 */
.mobile-card-list { display: none; }
@media (max-width: 640px) {
  .desktop-only-table { display: none; }
  .mobile-card-list {
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 12px 10px 2px;
  }
  .qsl-mobile-card {
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-height: 178px;
    padding: 12px 13px;
    border: 1px solid var(--line);
    border-radius: 12px;
    background: #fff;
  }
  .qmc-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    min-height: 24px;
  }
  .qmc-no {
    font-size: 12px;
    color: var(--muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .qmc-callname { font-size: 16px; }
  .qmc-tags { display: flex; gap: 4px; flex: none; }
  .qmc-main { display: flex; flex-direction: column; gap: 5px; flex: 1; }
  .qmc-call {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    min-height: 24px;
    font-size: 16px;
  }
  .qmc-call-main {
    display: flex;
    align-items: center;
    gap: 5px;
    flex: 1;
    min-width: 0;
    font-size: 16px;
  }
  .qmc-call-main > .strong { flex: none; }
  .qmc-country {
    min-width: 0;
    color: var(--muted);
    font-size: 12px;
  }
  .qmc-country :deep(.country-text) {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .qmc-region {
    flex: 0 1 auto;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    color: var(--muted);
    font-size: 12px;
  }
  .qmc-count {
    flex: none;
    padding: 1px 8px;
    border-radius: 999px;
    background: #eef2f8;
    color: #64748b;
    font-size: 11px;
    font-weight: 600;
  }
  .qmc-meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    min-height: 18px;
    color: var(--muted);
    font-size: 12px;
    white-space: nowrap;
    overflow: hidden;
  }
  .qmc-meta span { overflow: hidden; text-overflow: ellipsis; }
  .qmc-remark { max-width: 62%; }
  .qmc-foot {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 8px;
    align-items: center;
    padding-top: 8px;
    border-top: 1px dashed var(--line);
  }
  .qmc-foot .el-button { width: 100%; height: 32px; margin: 0; }
  .qmc-foot .el-dropdown { width: 100%; }
  .qmc-done {
    display: flex;
    align-items: center;
    justify-content: center;
    height: 32px;
    border-radius: 8px;
    background: #f0fdf4;
    color: #16a34a;
    font-size: 12px;
  }
  .qmc-done.muted-done { background: #f1f5f9; color: #64748b; }
  .mobile-empty { padding: 18px 0; text-align: center; font-size: 13px; }
}
.face-hint {
  margin-top: 6px;
  font-size: 12px;
  color: #b45309;
  line-height: 1.5;
}
.danger-item { color: var(--el-color-danger); }
.exchange-add {
  display: flex;
  gap: 8px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}
@media (max-width: 760px) {
  .grid-2 {
    grid-template-columns: 1fr;
  }
}

.qsl-stats { display: flex; flex-wrap: wrap; gap: 12px 24px; margin-top: 10px; }
.qsl-stat { display: flex; flex-direction: column; gap: 2px; }
.qsl-stat b { font-size: 20px; line-height: 1.2; }
.qsl-stat b.ok { color: #16a34a; }

.sign-link-box { display: flex; flex-direction: column; align-items: center; gap: 8px; margin-bottom: 12px; }
.sign-qr-switch { margin-bottom: 4px; }
@media print { .print-hide { display: none !important; } }
.sign-qr { width: 200px; height: 200px; border: 1px solid var(--line); border-radius: 10px; padding: 6px; background: #fff; }
.sign-url { font-size: 11px; color: var(--muted); word-break: break-all; text-align: center; }
/* 打印纸：屏幕上隐藏，打印时只输出这一块（配置小程序时按当前选择打印小程序码） */
.qr-print-sheet { display: none; }
@media print {
  .qr-print-sheet {
    display: block !important;
    text-align: center;
    padding: 16mm 0 0;
  }
  .qr-print-img {
    width: 60mm;
    height: 60mm;
    border: 0;
    border-radius: 0;
    background: #fff;
  }
  .qr-print-sheet .qr-print-title {
    font-size: 14pt;
    font-weight: 650;
    margin: 6mm 0 2mm;
  }
  .qr-print-mode { font-size: 10pt; margin: 0; }
  .qr-print-url {
    margin: 4mm 0 0;
    font-size: 8pt;
    color: #555;
    word-break: break-all;
  }
}
</style>
