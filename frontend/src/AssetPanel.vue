<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import QRCode from 'qrcode'
import { request } from './api'
import UiIcon from './UiIcon.vue'

const props = defineProps({ devices: { type: Array, default: () => [] }, admin: Boolean })
const emit = defineEmits(['reserve', 'updated'])
const assets = ref([]), keyword = ref(''), state = ref('ALL')
const loading = ref(false), saving = ref(false), loaded = ref(false), error = ref(''), notice = ref('')
const form = ref(null), labelAsset = ref(null), labelSvg = ref(''), qrBusy = ref(false)
const formElement = ref(null), labelElement = ref(null)
const labels = { AVAILABLE: '可预约', MAINTENANCE: '维护中', DISABLED: '停用', IDLE: '空闲', RESERVED: '当前时段已预约', IN_USE: '借用中' }
const today = new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 10)
const filtered = computed(() => assets.value.filter(a =>
  `${a.code} ${a.name} ${a.category} ${a.location} ${a.model} ${a.serialNumber} ${a.custodian}`.toLowerCase().includes(keyword.value.trim().toLowerCase())
  && (state.value === 'ALL' || a.borrowingState === state.value)))
const labelUrl = computed(() => labelAsset.value ? `${window.location.origin}/?equipment=${labelAsset.value.id}` : '')
const time = value => value ? String(value).replace('T', ' ').slice(0, 16) : '—'
const money = value => value === null || value === undefined ? '—' : new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' }).format(value)

async function load() {
  if (loading.value) return
  loading.value = true; error.value = ''
  try { assets.value = await request('/assets'); loaded.value = true }
  catch (e) { error.value = e.message }
  finally { loading.value = false }
}
async function edit(asset) {
  form.value = {
    id: asset.id, equipmentName: asset.name, model: asset.model, serialNumber: asset.serialNumber,
    manufacturer: asset.manufacturer, purchasedOn: asset.purchasedOn || '',
    assetValue: asset.assetValue ?? '', custodian: asset.custodian, description: asset.description
  }
  notice.value = ''; error.value = ''
  await nextTick()
  formElement.value?.scrollIntoView({ behavior: 'instant', block: 'start' })
  formElement.value?.querySelector('input')?.focus({ preventScroll: true })
}
async function save() {
  if (saving.value) return
  saving.value = true; error.value = ''; notice.value = ''
  const f = form.value
  try {
    await request(`/admin/assets/${f.id}`, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: f.model, serialNumber: f.serialNumber, manufacturer: f.manufacturer,
        purchasedOn: f.purchasedOn || null, assetValue: f.assetValue === '' ? null : Number(f.assetValue),
        custodian: f.custodian, description: f.description })
    })
    if (labelAsset.value?.id === f.id) { labelAsset.value = null; labelSvg.value = '' }
    form.value = null; notice.value = '设备台账已保存'; await load(); emit('updated')
  } catch (e) { error.value = e.message }
  finally { saving.value = false }
}
function xml(value) {
  return String(value ?? '').replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, '')
    .replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;' }[c]))
}
function lines(value, max = 19) {
  const result = []; let part = '', width = 0
  for (const char of Array.from(String(value))) {
    const next = /[\x00-\x7F]/.test(char) ? 0.55 : 1
    if (width + next > max && part) { result.push(part); part = ''; width = 0 }
    part += char; width += next
  }
  if (part) result.push(part)
  return result
}
async function showLabel(asset) {
  if (qrBusy.value) return
  qrBusy.value = true; error.value = ''; notice.value = ''; labelAsset.value = asset; labelSvg.value = ''
  try {
    const latest = await request(`/assets/${asset.id}`)
    labelAsset.value = latest
    const qr = await QRCode.toString(labelUrl.value, { type: 'svg', errorCorrectionLevel: 'M', margin: 4, width: 210, color: { dark: '#203a60', light: '#ffffff' } })
    let y = 76
    const name = lines(latest.name, 15).map(line => { const text = `<text x="28" y="${y}" font-size="23" font-weight="600">${xml(line)}</text>`; y += 31; return text }).join('')
    y += 8
    const details = [`编号：${latest.code}`, `分类：${latest.category}`, `位置：${latest.location}`].map(item =>
      lines(item, 21).map(line => { const text = `<text x="28" y="${y}" font-size="16">${xml(line)}</text>`; y += 25; return text }).join('')).join('')
    const height = Math.max(292, y + 32)
    // Only QRCode's own SVG and XML-escaped database text enter this markup.
    labelSvg.value = `<svg xmlns="http://www.w3.org/2000/svg" width="640" height="${height}" viewBox="0 0 640 ${height}" role="img" aria-label="${xml(latest.name)}设备标签"><rect x="1" y="1" width="638" height="${height - 2}" rx="12" fill="#ffffff" stroke="#a7bdcc"/><g font-family="Segoe UI,Microsoft YaHei,sans-serif" fill="#203a60"><text x="28" y="32" font-size="14">研序 LabSpace · 设备标签</text>${name}${details}</g>${qr.replace('<svg ', '<svg x="400" y="34" ')}<text x="505" y="264" text-anchor="middle" font-family="Microsoft YaHei,sans-serif" font-size="13" fill="#4d6475">扫码查看设备与预约入口</text></svg>`
    await nextTick()
    labelElement.value?.scrollIntoView({ behavior: 'instant', block: 'start' })
  } catch (e) { error.value = e.message; labelAsset.value = null }
  finally { qrBusy.value = false }
}
function downloadLabel() {
  if (!labelSvg.value || !labelAsset.value) return
  const href = URL.createObjectURL(new Blob([labelSvg.value], { type: 'image/svg+xml;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = href; link.download = `设备标签-${labelAsset.value.code.replace(/[<>:"/\\|?*\u0000-\u001f]/g, '_')}.svg`
  link.click(); setTimeout(() => URL.revokeObjectURL(href), 1000)
}
function printLabel() {
  if (!labelSvg.value) return
  const popup = window.open('', '_blank', 'width=850,height=700')
  if (!popup) { error.value = '打印预览窗口被浏览器拦截，请允许本页弹出窗口后重试'; return }
  popup.opener = null
  popup.document.write(`<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><title>设备二维码标签打印</title><style>body{font-family:Microsoft YaHei,sans-serif;margin:30px;color:#203a60}body>svg{display:block;width:100%;max-width:160mm;height:auto}button{padding:12px 20px;margin-bottom:20px;font:inherit;cursor:pointer}@media print{body{margin:0}button,p{display:none}body>svg{max-width:160mm}}</style></head><body>${labelSvg.value}</body></html>`)
  popup.document.close()
  const button = popup.document.createElement('button')
  button.textContent = '打印此标签'; button.addEventListener('click', () => popup.print())
  popup.document.body.prepend(button)
  popup.focus()
}
onMounted(load)
watch(() => props.devices, load)
</script>

<template>
<section class="asset-panel" :aria-busy="loading || saving">
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="notice" class="success" role="status">{{ notice }}</p>
  <div class="section-heading">
    <div><h2>设备资产台账 <span>{{ filtered.length }}</span></h2><p>资产资料与当前借用状态分开管理；未归还的设备始终显示借用中。</p></div>
    <button class="secondary" :disabled="loading" @click="load"><UiIcon name="refresh" :size="16"/>刷新台账</button>
  </div>

  <form v-if="form" ref="formElement" class="panel ledger-form" @submit.prevent="save">
    <h2>编辑资产资料</h2><p class="muted">{{ form.equipmentName }}</p>
    <div class="ledger-form-grid">
      <label>型号<input v-model="form.model" maxlength="100"></label>
      <label>出厂序列号<input v-model="form.serialNumber" maxlength="100"></label>
      <label>生产厂家<input v-model="form.manufacturer" maxlength="100"></label>
      <label>保管责任人<input v-model="form.custodian" maxlength="100"></label>
      <label>购置日期<input v-model="form.purchasedOn" type="date" :max="today"></label>
      <label>资产原值（元）<input v-model="form.assetValue" type="number" min="0" max="9999999999.99" step="0.01"></label>
    </div>
    <label>台账备注<textarea v-model="form.description" maxlength="1000" rows="3"></textarea></label>
    <div class="actions"><button :disabled="saving">{{ saving ? '保存中…' : '保存台账' }}</button><button type="button" class="secondary" :disabled="saving" @click="form=null">关闭编辑</button></div>
  </form>

  <article v-if="labelAsset" ref="labelElement" class="label-panel">
    <div class="label-heading"><h2>设备二维码标签</h2><button class="secondary" :disabled="qrBusy" @click="labelAsset=null;labelSvg=''">关闭标签</button></div>
    <p v-if="qrBusy" class="muted" role="status">正在生成标签…</p>
    <div v-else class="label-preview" v-html="labelSvg"></div>
    <label class="label-address">标签入口<input :value="labelUrl" readonly aria-label="标签入口地址"></label>
    <p class="muted label-help">二维码使用当前系统地址。手机扫码前需能访问同一地址；127.0.0.1 或 localhost 地址仅适用于当前电脑。</p>
    <div class="actions"><button :disabled="!labelSvg || qrBusy" @click="downloadLabel">下载 SVG 标签</button><button class="secondary" :disabled="!labelSvg || qrBusy" @click="printLabel">打印标签</button></div>
  </article>

  <div class="ledger-toolbar">
    <label class="ledger-search">检索台账<input v-model="keyword" placeholder="设备、型号、序列号或责任人"></label>
    <label class="ledger-state">借用状态<select v-model="state"><option value="ALL">全部状态</option><option value="IDLE">空闲</option><option value="RESERVED">当前时段已预约</option><option value="IN_USE">借用中</option><option value="MAINTENANCE">维护中</option><option value="DISABLED">停用</option></select></label>
  </div>
  <div v-if="loading && !loaded" class="module-loading" role="status"><div class="loading-tiles"><span></span><span></span><span></span></div><p>正在读取设备资产资料…</p></div>
  <div v-else-if="filtered.length" class="asset-table-wrap" tabindex="0" aria-label="设备资产台账，可横向滚动">
    <table class="asset-table"><caption class="sr-only">设备资产资料与借用状态</caption>
      <thead><tr><th scope="col">设备 / 编号</th><th scope="col">分类 / 位置</th><th scope="col">型号 / 序列号</th><th scope="col">资产资料</th><th scope="col">状态与下一预约</th><th scope="col">操作</th></tr></thead>
      <tbody><tr v-for="asset in filtered" :key="asset.id">
        <td><strong>{{ asset.name }}</strong><span class="code">{{ asset.code }}</span></td>
        <td>{{ asset.category }}<small>{{ asset.location }}</small></td>
        <td>{{ asset.model || '未登记型号' }}<small>{{ asset.serialNumber || '未登记序列号' }}</small></td>
        <td>{{ asset.custodian || '未登记责任人' }}<small>{{ asset.manufacturer || '未登记厂家' }}</small><small>购置 {{ asset.purchasedOn || '—' }} · {{ money(asset.assetValue) }}</small></td>
        <td><span class="badge" :class="asset.borrowingState">{{ labels[asset.borrowingState] }}</span><small>设备：{{ labels[asset.status] }}</small><small>下一预约 {{ time(asset.nextBookingAt) }}</small></td>
        <td><div class="ledger-actions"><button :disabled="asset.status!=='AVAILABLE'" @click="emit('reserve',asset)">预约设备</button><button class="secondary" :disabled="qrBusy" @click="showLabel(asset)">二维码标签</button><button v-if="admin" class="secondary" :disabled="saving" @click="edit(asset)">编辑台账</button></div></td>
      </tr></tbody>
    </table>
  </div>
  <div v-else-if="loaded" class="empty"><h2>暂无符合条件的资产</h2><p>调整检索内容或借用状态，再查找设备。</p><button class="secondary" @click="keyword='';state='ALL'">清除台账筛选</button></div>
</section>
</template>

<style scoped>
.asset-panel{min-width:0}.ledger-toolbar{display:flex;gap:18px;align-items:flex-end;margin:25px 0 18px}.ledger-toolbar label{display:grid;gap:7px;font-size:13px;color:var(--ink)}.ledger-search{flex:1;max-width:480px}.ledger-state{min-width:180px}.asset-table-wrap{width:100%;max-width:100%;overflow:auto;border:1px solid var(--line);border-radius:var(--radius-md);background:#fff}.asset-table-wrap:focus-visible{outline:3px solid var(--focus);outline-offset:3px}.asset-table{width:100%;min-width:1060px;border-collapse:collapse;text-align:left;font-size:13px}.asset-table th{padding:17px 18px;background:#e6eef3;color:var(--primary);font-weight:600;white-space:nowrap}.asset-table td{padding:18px;vertical-align:top;border-top:1px solid var(--line);min-width:140px;max-width:230px;overflow-wrap:anywhere}.asset-table td:first-child{min-width:185px}.asset-table strong{font-size:14px;display:block;color:var(--ink);font-weight:600}.asset-table small,.asset-table .code{display:block;margin-top:6px;color:var(--muted);font-size:12px}.ledger-actions{display:grid;gap:7px;min-width:106px}.ledger-actions button{font-size:12px;padding:9px 12px}.badge.IDLE{background:#e8f3ec;color:#27624b}.badge.RESERVED{background:#e9f1f8;color:#27577b}.ledger-form{max-width:900px}.ledger-form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:15px}.label-panel{margin-bottom:24px;max-width:900px}.label-heading{display:flex;justify-content:space-between;align-items:center;gap:16px}.label-heading h2{margin:0;font-size:20px}.label-preview{margin:22px 0 16px;max-width:640px}.label-preview:deep(> svg){width:100%;height:auto;display:block}.label-address{display:grid;gap:7px;font-size:13px}.label-address input{font-size:12px}.label-help{max-width:70ch;font-size:12px;line-height:1.9}.label-panel .actions{margin-top:18px}@media(max-width:680px){.ledger-toolbar{align-items:stretch;flex-direction:column;gap:13px}.ledger-search{max-width:none}.ledger-state{min-width:0}.ledger-form-grid{grid-template-columns:1fr}.label-panel{padding:20px}.label-heading{align-items:flex-start}.label-heading h2{font-size:19px}.label-heading button{padding-inline:12px;font-size:12px}.label-preview{margin-top:18px}.asset-table th,.asset-table td{padding:15px}.ledger-form{padding:22px}}
</style>
