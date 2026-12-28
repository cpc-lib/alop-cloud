<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import {
  downloadInvoicePdf,
  getInvoiceDownloadUrl,
  listInvoices,
  listMyInvoiceApplications,
  type CustomerInvoiceApplicationItem
} from '@/api/invoice'

const STATUS_LABEL: Record<string, string> = {
  ISSUED: '已开具',
  PENDING: '开票中',
  PROCESSING: '开票中',
  FAILED: '开票失败',
  RED_FLUSHED: '已红冲'
}

const APP_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  SUBMITTED: '待财务开具',
  APPROVED: '已审核待开',
  ISSUING: '开票中',
  ISSUED: '已开蓝票',
  REJECTED: '已驳回',
  FAILED: '开票失败'
}

const INVOICE_TYPE_LABEL: Record<string, string> = {
  VAT_SPECIAL: '增值税专票',
  VAT_SPECIAL_E: '数电增值税专票',
  VAT_NORMAL: '增值税普票',
  VAT_NORMAL_E: '数电增值税普票'
}

const activeTab = ref<'invoices' | 'applications'>('invoices')
const items = ref<any[]>([])
const applications = ref<CustomerInvoiceApplicationItem[]>([])
const downloadingId = ref<string | number | null>(null)
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const [invRes, appRes] = await Promise.all([
      listInvoices(),
      listMyInvoiceApplications().catch(() => [])
    ])
    items.value = Array.isArray(invRes) ? invRes : []
    applications.value = Array.isArray(appRes) ? appRes : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取发票列表失败'
  }
}

function goApply() {
  uni.navigateTo({ url: '/pages/invoice/apply' })
}

function formatDate(raw?: string | null) {
  if (!raw) return '-'
  return String(raw).replace('T', ' ').slice(0, 16)
}

async function handleDownloadPdf(inv: any) {
  if (!inv?.invoiceId || downloadingId.value) return
  downloadingId.value = inv.invoiceId
  try {
    const meta = await downloadInvoicePdf(inv.invoiceId, inv.invoiceNo)
    const msg = meta.source === 'NUONUO_OFFICIAL'
      ? '诺诺官方电子发票 PDF 已下载'
      : '电子发票 PDF 已开始下载'
    uni.showToast({ title: msg, icon: 'success' })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '下载 PDF 失败', icon: 'none' })
  } finally {
    downloadingId.value = null
  }
}

async function handleCopyNuonuoLink(inv: any) {
  if (!inv?.invoiceId) return
  try {
    const links = await getInvoiceDownloadUrl(inv.invoiceId)
    const targetUrl = links?.pdfUrl || inv.pdfUrl
    if (!targetUrl) {
      uni.showToast({ title: '暂未同步诺诺官方 PDF 地址', icon: 'none' })
      return
    }
    uni.setClipboardData({
      data: targetUrl,
      success: () => uni.showToast({ title: '已复制诺诺官方 PDF 地址', icon: 'success' })
    })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '获取诺诺地址失败', icon: 'none' })
  }
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view style="flex: 1; min-width: 0; padding-right: 16rpx">
        <view class="m-page-title">我的电子发票</view>
        <view class="m-page-sub">查看已开具蓝/红字电子发票与开票申请进度</view>
      </view>
      <button class="m-btn-sm" style="flex-shrink: 0" @click="goApply">申请开票</button>
    </view>

    <view class="inv-tabs">
      <view
        class="inv-tab"
        :class="{ 'is-active': activeTab === 'invoices' }"
        @click="activeTab = 'invoices'"
      >
        已开发票 ({{ items.length }})
      </view>
      <view
        class="inv-tab"
        :class="{ 'is-active': activeTab === 'applications' }"
        @click="activeTab = 'applications'"
      >
        申请进度 ({{ applications.length }})
      </view>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <template v-if="activeTab === 'invoices'">
      <view v-if="items.length === 0" class="m-empty">暂无已开具发票，可点击右上角发起开票申请</view>

      <view v-for="inv in items" :key="inv.invoiceId" class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">{{ inv.invoiceNo }}</text>
          <text
            class="m-badge"
            style="flex-shrink: 0; white-space: nowrap"
            :class="{ 'm-badge-danger': inv.blueOrRed === 'RED' || inv.status === 'RED_FLUSHED' }"
          >
            {{ inv.blueOrRed === 'RED' ? '红票' : '蓝票' }} · {{ STATUS_LABEL[inv.status] || inv.status }}
          </text>
        </view>
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">发票种类</text>
            <text class="m-kv-val">{{ INVOICE_TYPE_LABEL[inv.invoiceType] || '增值税普票' }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">开票金额 / 税额</text>
            <text class="m-amount">
              ¥{{ Number(inv.amount || 0).toFixed(2) }}
              <text style="font-size: 22rpx; font-weight: 500; color: var(--m-ink-muted)">
                (税 ¥{{ Number(inv.taxAmount || 0).toFixed(2) }})
              </text>
            </text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">版式来源</text>
            <text v-if="inv.pdfUrl" class="inv-source-official">
              诺诺官方原件{{ inv.ofdUrl ? ' · PDF/OFD' : ' · PDF' }}{{ inv.xmlUrl ? '/XML' : '' }}
            </text>
            <text v-else class="m-kv-val">平台电子版式</text>
          </view>
        </view>
        <view class="inv-card-actions">
          <button
            v-if="inv.pdfUrl"
            class="inv-link-btn"
            @click="handleCopyNuonuoLink(inv)"
          >
            复制诺诺官方链接
          </button>
          <button
            class="inv-pdf-btn"
            :disabled="downloadingId === inv.invoiceId"
            @click="handleDownloadPdf(inv)"
          >
            {{ downloadingId === inv.invoiceId ? '正在获取 PDF...' : '下载电子发票 PDF' }}
          </button>
        </view>
      </view>
    </template>

    <template v-else>
      <view v-if="applications.length === 0" class="m-empty">暂无开票申请记录</view>

      <view v-for="app in applications" :key="app.applicationId" class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">{{ app.applicationNo }}</text>
          <text
            class="m-badge"
            style="flex-shrink: 0; white-space: nowrap"
            :class="{
              'm-badge-success': app.status === 'ISSUED',
              'm-badge-warn': app.status === 'SUBMITTED' || app.status === 'APPROVED',
              'm-badge-danger': app.status === 'REJECTED' || app.status === 'FAILED'
            }"
          >
            {{ APP_STATUS_LABEL[app.status] || app.status }}
          </text>
        </view>
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">发票抬头</text>
            <text class="m-kv-val">{{ app.title }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">发票种类</text>
            <text class="m-kv-val">{{ INVOICE_TYPE_LABEL[app.invoiceType] || '增值税普票' }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">申请金额</text>
            <text class="m-amount">¥{{ Number(app.requestedAmount || 0).toFixed(2) }}</text>
          </view>
          <view v-if="app.submittedAt" class="m-kv-row">
            <text class="m-kv-label">提交时间</text>
            <text class="m-kv-val">{{ formatDate(app.submittedAt) }}</text>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<style scoped>
.inv-tabs {
  display: flex;
  gap: 16rpx;
  margin-bottom: 24rpx;
}
.inv-tab {
  flex: 1;
  text-align: center;
  padding: 16rpx 12rpx;
  border-radius: 16rpx;
  font-size: 26rpx;
  font-weight: 600;
  color: var(--m-ink-secondary, #4c5b56);
  background: var(--m-surface, #ffffff);
  border: 1px solid var(--m-border, #ecefed);
}
.inv-tab.is-active {
  color: #ffffff;
  background: var(--m-accent, #0e6f64);
  border-color: var(--m-accent, #0e6f64);
}
.inv-card-actions {
  margin-top: 20rpx;
  padding-top: 18rpx;
  border-top: 1px dashed var(--m-border, #ecefed);
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 14rpx;
  flex-wrap: wrap;
}
.inv-source-official {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
  background: var(--m-accent-soft, #e9f4f2);
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
}
.inv-link-btn {
  margin: 0;
  padding: 0 22rpx;
  height: 68rpx;
  line-height: 68rpx;
  border-radius: 14rpx;
  font-size: 24rpx;
  font-weight: 600;
  color: var(--m-ink-secondary, #33413d);
  background: var(--m-surface-muted, #f4f6f5);
  border: 1px solid var(--m-border, #dde3e0);
}
.inv-pdf-btn {
  margin: 0;
  padding: 0 28rpx;
  height: 68rpx;
  line-height: 68rpx;
  border-radius: 14rpx;
  font-size: 25rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
  background: var(--m-accent-soft, #e9f4f2);
  border: 1px solid var(--m-accent-border, #bde0d9);
}
</style>
