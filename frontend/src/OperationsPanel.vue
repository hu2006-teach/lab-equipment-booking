<script setup>
import {computed,onMounted,ref} from 'vue'
import {useInlineForm} from './useInlineForm'
import {request} from './api'
const props=defineProps({mode:String,admin:Boolean,devices:Array})
const emit=defineEmits(['updated'])
const loaded=ref(false)
const dashboard=ref(null),tickets=ref([]),error=ref(''),message=ref(''),busy=ref(false)
const {form,formPanel,openForm,closeForm}=useInlineForm()
const labels={OPEN:'待受理',PROCESSING:'维修中',RESOLVED:'已修复',DISMISSED:'已驳回',PENDING:'待审批',APPROVED:'已通过',IN_USE:'使用中',COMPLETED:'已完成',CANCELLED:'已取消',REJECTED:'已驳回'}
// JDBC drivers may expose aggregate column aliases in different cases.
const val=(row,key)=>row?.[Object.keys(row||{}).find(k=>k.toLowerCase()===key.toLowerCase())]
const count=(rows,status)=>Number(val((rows||[]).find(r=>val(r,'status')===status),'total')||0)
const weeklyTotal=computed(()=>(dashboard.value?.trend||[]).reduce((sum,day)=>sum+Number(day.count),0))
const tickStep=computed(()=>{
 const halfPeak=Math.max(1,...(dashboard.value?.trend||[]).map(day=>Number(day.count)/2))
 const magnitude=10**Math.floor(Math.log10(halfPeak))
 return [1,2,5,10].find(step=>step*magnitude>=halfPeak)*magnitude
})
const equipmentTotal=computed(()=>(dashboard.value?.categories||[]).reduce((sum,row)=>sum+Number(val(row,'total')),0))
const time=v=>v?String(v).replace('T',' ').slice(0,16):'—'
async function load(){const [d,t]=await Promise.all([request('/workbench'),request('/maintenance')]);dashboard.value=d;tickets.value=t;loaded.value=true}
async function run(fn){if(busy.value)return;busy.value=true;error.value='';message.value='';try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}}
async function submit(){await run(async()=>{
 const f=form.value,path=f.action?`/admin/maintenance/${f.id}/${f.action}`:'/maintenance'
 await request(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(f)})
 form.value=null;message.value='操作已保存，设备状态已同步';await load();emit('updated')
});if(!form.value)await closeForm()}
async function start(ticket){await run(async()=>{
 await request(`/admin/maintenance/${val(ticket,'id')}/start`,{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})
 message.value='已开始维修，设备暂停预约及领用';await load();emit('updated')
})}
onMounted(()=>run(load))
</script>
<template>
<section class="operations" :aria-busy="busy">
 <p v-if="error" role="alert" class="error">{{error}}</p><p v-if="message" role="status" class="success">{{message}}</p>
 <div class="actions"><span v-if="mode==='overview'" class="workbench-scope">{{admin?'全平台预约与报修':'我的预约与报修'}}</span><button :disabled="busy" class="secondary" @click="run(load)">刷新数据</button><button v-if="mode==='maintenance'" :disabled="busy" @click="openForm($event,{equipmentId:'',description:''})">提交报修</button></div>
 <div v-if="busy&&!loaded" class="module-loading" role="status" aria-label="正在加载数据"><div class="loading-tiles"><span></span><span></span><span></span></div><p>正在读取预约与报修数据…</p></div>
 <template v-if="mode==='overview'&&dashboard">
  <div class="ops-metrics"><article><span>预约待审批</span><strong>{{count(dashboard.bookingCounts,'PENDING')}}</strong></article><article><span>正在使用</span><strong>{{count(dashboard.bookingCounts,'IN_USE')}}</strong></article><article><span>逾期未归还</span><strong :class="{warn:dashboard.overdue.length}">{{dashboard.overdue.length}}</strong></article><article><span>待处理报修</span><strong>{{count(dashboard.ticketCounts,'OPEN')+count(dashboard.ticketCounts,'PROCESSING')}}</strong></article></div>
  <div class="ops-grid">
   <article class="forecast-panel">
    <h2>近七日预约申请</h2>
    <p class="forecast-total"><strong>{{weeklyTotal}}</strong> 笔申请</p>
    <div v-if="dashboard.trend.length" class="chart-shell">
     <div class="chart-axis" aria-hidden="true"><span v-for="tick in [tickStep*2,tickStep,0]" :key="tick">{{tick}}</span></div>
     <ol class="trend" aria-label="按创建日期统计的每日申请数">
      <li v-for="day in dashboard.trend" :key="day.date" class="trend-column">
       <div class="trend-track">
        <div aria-hidden="true" :style="{height:day.count/(tickStep*2)*100+'%'}"></div>
        <strong :style="{bottom:day.count/(tickStep*2)*100+'%'}">{{day.count}}<span class="sr-only"> 笔</span></strong>
       </div>
       <time :datetime="day.date">{{day.date.slice(5)}}</time>
      </li>
     </ol>
    </div>
    <p v-else class="trend-empty">暂无趋势数据。</p>
   </article>
   <article class="inventory-panel">
    <h2>设备分类分布</h2>
    <div v-for="row in dashboard.categories" :key="val(row,'category')" class="category-row">
     <span>{{val(row,'category')}}</span>
     <i class="share-track" aria-hidden="true"><i :style="{width:(equipmentTotal?Number(val(row,'total'))/equipmentTotal*100:0)+'%'}"></i></i>
     <strong>{{val(row,'total')}} 台</strong>
    </div>
    <p v-if="!dashboard.categories.length" class="muted">暂无设备分类。</p>
    <h2 class="ticket-title">工单状态</h2>
    <dl class="ticket-states"><div v-for="state in ['OPEN','PROCESSING','RESOLVED','DISMISSED']" :key="state">
     <dt>{{labels[state]}}</dt><dd>{{count(dashboard.ticketCounts,state)}}</dd>
    </div></dl>
   </article></div>
  <article class="overdue-panel"><h2>逾期设备待办</h2><div v-for="row in dashboard.overdue" :key="val(row,'id')" class="overdue-row"><strong>#{{val(row,'id')}} · {{val(row,'equipmentName')}}</strong><span>{{val(row,'username')}} · 应归还 {{time(val(row,'endTime'))}}</span><span class="badge MAINTENANCE">逾期未归还</span></div><p v-if="!dashboard.overdue.length" class="muted">当前没有逾期记录。</p></article>
 </template>
 <template v-if="mode==='maintenance'">
  <p class="muted">{{admin?'受理故障、暂停设备使用并记录维修结果。':'提交故障描述，跟踪自己的报修进度。'}}同一设备仅保留一个未结束工单。</p>
  <form v-if="form" ref="formPanel" class="panel" @submit.prevent="submit"><h2>{{form.action==='resolve'?'完成维修':form.action==='dismiss'?'驳回工单':'设备故障报修'}}</h2>
   <template v-if="!form.action"><label>故障设备<select v-model="form.equipmentId" required><option value="" disabled>请选择设备</option><option v-for="d in devices" :key="d.id" :value="d.id">{{d.code}} · {{d.name}}</option></select></label><label>故障描述<textarea v-model="form.description" required maxlength="1000" rows="4" placeholder="请说明故障表现、发现时间及对实验的影响"></textarea></label></template>
   <template v-else><label>处理结果<textarea v-model="form.note" required maxlength="1000" rows="4"></textarea></label><label v-if="form.action==='resolve'" class="check-row"><input v-model="form.restore" type="checkbox">确认设备已修复并恢复可预约</label><p class="muted" v-if="form.action==='resolve'">未勾选时保留当前维护状态；停用设备或尚有未归还记录时不能自动恢复。</p></template>
   <div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" :disabled="busy" @click="closeForm">取消</button></div>
  </form>
  <div class="records"><article tabindex="-1" v-for="ticket in tickets" :key="val(ticket,'id')"><div class="card-top"><span class="code">工单 #{{val(ticket,'id')}} · {{val(ticket,'reporter')}}</span><span class="badge" :class="val(ticket,'status')">{{labels[val(ticket,'status')]}}</span></div><h2>{{val(ticket,'equipmentName')}}</h2><p>{{val(ticket,'description')}}</p><p class="muted">提交 {{time(val(ticket,'createdAt'))}} · 受理 {{time(val(ticket,'startedAt'))}}</p><p v-if="val(ticket,'handler')" class="muted">处理人 {{val(ticket,'handler')}} · 结束 {{time(val(ticket,'closedAt'))}}</p><p v-if="val(ticket,'resultNote')">处理结果：{{val(ticket,'resultNote')}}</p><div v-if="admin" class="actions"><template v-if="val(ticket,'status')==='OPEN'"><button :disabled="busy" @click="start(ticket)">开始维修</button><button :disabled="busy" class="secondary" @click="openForm($event,{id:val(ticket,'id'),action:'dismiss',note:''})">驳回</button></template><button v-if="val(ticket,'status')==='PROCESSING'" :disabled="busy" @click="openForm($event,{id:val(ticket,'id'),action:'resolve',note:'',restore:false})">完成维修</button></div></article></div><p v-if="loaded&&!tickets.length" class="empty">暂无报修记录。</p>
 </template>
</section>
</template>

<style scoped>
.ops-metrics { gap: 0; padding-block: 16px; margin: 18px 0; border-block: 1px solid var(--line); }
.ops-metrics article { padding: 2px clamp(12px,2.1vw,30px); border: 0; border-radius: 0; background: transparent; box-shadow: none; gap: 6px; min-width: 0; }
.ops-metrics article + article { border-left: 1px solid var(--line); }
.ops-metrics article:first-child { padding-left: 0; }
.ops-metrics strong { font-size: clamp(33px,3.3vw,52px); letter-spacing: -.055em; font-weight: 550; color: #183b36; }
.ops-grid { align-items: start; grid-template-columns: minmax(0,1.5fr) minmax(260px,1fr); }
.ops-grid > article, .overdue-panel { border-radius: 20px; padding: clamp(19px,2.2vw,32px); min-width: 0; }
.ops-grid .forecast-panel { color: #f3f6ef; border-color: #193c35; background: radial-gradient(ellipse at 100% 0%,#2c4a3e,transparent 60%),linear-gradient(118deg,#122b29,#123630); }
.forecast-panel h2, .inventory-panel h2, .overdue-panel h2 { font-size: 20px; letter-spacing: -.035em; margin: 0; }
.forecast-total { display: flex; align-items: baseline; gap: 10px; margin: 10px 0 22px; color: #c3d5cb; font-size: 13px; }
.forecast-total strong { color: #f9fcf3; font-size: clamp(46px,4.2vw,66px); font-weight: 520; letter-spacing: -.065em; line-height: 1.08; }
.chart-shell { --plot-height: 138px; position: relative; padding-top: 18px; font-variant-numeric: tabular-nums; }
.chart-axis { position: absolute; inset: 18px 0 auto; height: var(--plot-height); display: flex; flex-direction: column; justify-content: space-between; color: #abc0b4; font-size: 10px; }
.chart-axis span { display: flex; align-items: center; height: 0; gap: 6px; line-height: 1; }
.chart-axis span::after { content: ''; flex: 1; height: 1px; background: rgb(205 229 213 / .16); }
.forecast-panel .trend { position: relative; height: auto; display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); align-items: end; margin: 0 0 0 26px; gap: 4px; }
.forecast-panel .trend-column { text-align: center; }
.forecast-panel .trend-track { position: relative; width: 59%; max-width: 46px; height: var(--plot-height); background: transparent; border-radius: 5px 5px 0 0; margin: 0 auto 9px; }
.forecast-panel .trend-track > div { background: linear-gradient(0deg,#5ba788,#b2dfaa); }
.forecast-panel .trend-column strong { position: absolute; left: 50%; transform: translate(-50%,-4px); font-size: 12px; line-height: 1; color: #eef5ea; }
.trend-column time { display: block; font-size: 11px; white-space: nowrap; color: #c7d9cf; }
.trend-empty { color: #c7d9cf; }
.inventory-panel .category-row { display: grid; align-items: center; grid-template-columns: minmax(6em,1.6fr) minmax(20px,1fr) max-content; border: none; gap: 12px; padding: 9px 0; }
.category-row > span { overflow-wrap: anywhere; }
.share-track { height: 4px; border-radius: 4px; overflow: hidden; background: #e2eae1; }
.share-track i { height: 100%; display: block; background: #64917f; border-radius: inherit; }
.inventory-panel .ticket-title { margin: 19px 0 12px; padding-top: 18px; border-top: 1px solid var(--line); }
.ticket-states { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 11px 22px; margin: 0; }
.ticket-states div { display: flex; justify-content: space-between; align-items: baseline; gap: 5px; }
.ticket-states dt { color: var(--muted); font-size: 13px; }
.ticket-states dd { margin: 0; font-variant-numeric: tabular-nums; font-weight: 600; color: var(--primary); }
.overdue-panel .muted { margin-bottom: 0; }
@media (max-width: 1000px) { .ops-grid { grid-template-columns: 1fr; } }
@media (max-width: 650px) {
 .ops-metrics { grid-template-columns: repeat(2,minmax(0,1fr)); row-gap: 18px; }
 .ops-metrics article:nth-child(odd) { padding-left: 0; border-left: 0; }
 .chart-shell { --plot-height: 112px; }
 .forecast-panel .trend { margin-left: 20px; gap: 1px; }
 .trend-column time { font-size: 10px; }
}
</style>

