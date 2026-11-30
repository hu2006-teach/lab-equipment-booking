<script setup>
import {computed,onMounted,ref} from 'vue'
import {request} from './api'
const props=defineProps({mode:String,admin:Boolean,devices:Array})
const emit=defineEmits(['updated'])
const loaded=ref(false)
const dashboard=ref(null),tickets=ref([]),error=ref(''),message=ref(''),busy=ref(false),form=ref(null)
const labels={OPEN:'待受理',PROCESSING:'维修中',RESOLVED:'已修复',DISMISSED:'已驳回',PENDING:'待审批',APPROVED:'已通过',IN_USE:'使用中',COMPLETED:'已完成',CANCELLED:'已取消',REJECTED:'已驳回'}
// JDBC drivers may expose aggregate column aliases in different cases.
const val=(row,key)=>row?.[Object.keys(row||{}).find(k=>k.toLowerCase()===key.toLowerCase())]
const count=(rows,status)=>Number(val((rows||[]).find(r=>val(r,'status')===status),'total')||0)
const maxTrend=computed(()=>Math.max(1,...(dashboard.value?.trend||[]).map(r=>r.count)))
const time=v=>v?String(v).replace('T',' ').slice(0,16):'—'
async function load(){const [d,t]=await Promise.all([request('/workbench'),request('/maintenance')]);dashboard.value=d;tickets.value=t;loaded.value=true}
async function run(fn){if(busy.value)return;busy.value=true;error.value='';message.value='';try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}}
async function submit(){await run(async()=>{
 const f=form.value,path=f.action?`/admin/maintenance/${f.id}/${f.action}`:'/maintenance'
 await request(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(f)})
 form.value=null;message.value='操作已保存，设备状态已同步';await load();emit('updated')
})}
async function start(ticket){await run(async()=>{
 await request(`/admin/maintenance/${val(ticket,'id')}/start`,{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})
 message.value='已开始维修，设备暂停预约及领用';await load();emit('updated')
})}
onMounted(()=>run(load))
</script>
<template>
<section class="operations" :aria-busy="busy">
 <p v-if="error" role="alert" class="error">{{error}}</p><p v-if="message" role="status" class="success">{{message}}</p>
 <div class="actions"><button :disabled="busy" class="secondary" @click="run(load)">刷新数据</button><button v-if="mode==='maintenance'" :disabled="busy" @click="form={equipmentId:'',description:''}">提交报修</button></div>
 <div v-if="busy&&!loaded" class="module-loading" role="status" aria-label="正在加载数据"><div class="loading-tiles"><span></span><span></span><span></span></div><p>正在读取预约与报修数据…</p></div>
 <template v-if="mode==='overview'&&dashboard">
  <p class="muted">{{admin?'全平台管理数据':'仅统计你的预约与报修记录'}} · 最近七天按北京时间汇总</p>
  <div class="ops-metrics"><article><span>预约待审批</span><strong>{{count(dashboard.bookingCounts,'PENDING')}}</strong></article><article><span>正在使用</span><strong>{{count(dashboard.bookingCounts,'IN_USE')}}</strong></article><article><span>逾期未归还</span><strong class="warn">{{dashboard.overdue.length}}</strong></article><article><span>待处理报修</span><strong>{{count(dashboard.ticketCounts,'OPEN')+count(dashboard.ticketCounts,'PROCESSING')}}</strong></article></div>
  <div class="ops-grid"><article><h2>近七日预约申请</h2><p class="muted">包含各状态申请，按创建日期计数</p><div class="trend" role="img" aria-label="近七天每日预约申请数量"><div v-for="day in dashboard.trend" :key="day.date" class="trend-column"><strong>{{day.count}}</strong><div class="trend-track"><div :style="{height:day.count/maxTrend*100+'%'}"></div></div><span>{{day.date.slice(5)}}</span></div></div></article><article><h2>设备分类分布</h2><div v-for="row in dashboard.categories" :key="val(row,'category')" class="category-row"><span>{{val(row,'category')}}</span><strong>{{val(row,'total')}} 台</strong></div><h2>工单状态</h2><div v-for="state in ['OPEN','PROCESSING','RESOLVED','DISMISSED']" :key="state" class="category-row"><span>{{labels[state]}}</span><strong>{{count(dashboard.ticketCounts,state)}}</strong></div></article></div>
  <article class="overdue-panel"><h2>逾期设备待办</h2><p class="muted">超过预约结束时间且仍在使用的记录；归还后自动移出清单。</p><div v-for="row in dashboard.overdue" :key="val(row,'id')" class="overdue-row"><strong>#{{val(row,'id')}} · {{val(row,'equipmentName')}}</strong><span>{{val(row,'username')}} · 应归还 {{time(val(row,'endTime'))}}</span><span class="badge MAINTENANCE">逾期未归还</span></div><p v-if="!dashboard.overdue.length" class="muted">当前没有逾期记录。</p></article>
 </template>
 <template v-if="mode==='maintenance'">
  <p class="muted">{{admin?'受理故障、暂停设备使用并记录维修结果。':'提交故障描述，跟踪自己的报修进度。'}}同一设备仅保留一个未结束工单。</p>
  <form v-if="form" class="panel" @submit.prevent="submit"><h2>{{form.action==='resolve'?'完成维修':form.action==='dismiss'?'驳回工单':'设备故障报修'}}</h2>
   <template v-if="!form.action"><label>故障设备<select v-model="form.equipmentId" required><option value="" disabled>请选择设备</option><option v-for="d in devices" :key="d.id" :value="d.id">{{d.code}} · {{d.name}}</option></select></label><label>故障描述<textarea v-model="form.description" required maxlength="1000" rows="4" placeholder="请说明故障表现、发现时间及对实验的影响"></textarea></label></template>
   <template v-else><label>处理结果<textarea v-model="form.note" required maxlength="1000" rows="4"></textarea></label><label v-if="form.action==='resolve'" class="check-row"><input v-model="form.restore" type="checkbox">确认设备已修复并恢复可预约</label><p class="muted" v-if="form.action==='resolve'">未勾选时保留当前维护状态；停用设备或尚有未归还记录时不能自动恢复。</p></template>
   <div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" @click="form=null">取消</button></div>
  </form>
  <div class="records"><article v-for="ticket in tickets" :key="val(ticket,'id')"><div class="card-top"><span class="code">工单 #{{val(ticket,'id')}} · {{val(ticket,'reporter')}}</span><span class="badge" :class="val(ticket,'status')">{{labels[val(ticket,'status')]}}</span></div><h2>{{val(ticket,'equipmentName')}}</h2><p>{{val(ticket,'description')}}</p><p class="muted">提交 {{time(val(ticket,'createdAt'))}} · 受理 {{time(val(ticket,'startedAt'))}}</p><p v-if="val(ticket,'handler')" class="muted">处理人 {{val(ticket,'handler')}} · 结束 {{time(val(ticket,'closedAt'))}}</p><p v-if="val(ticket,'resultNote')">处理结果：{{val(ticket,'resultNote')}}</p><div v-if="admin" class="actions"><template v-if="val(ticket,'status')==='OPEN'"><button :disabled="busy" @click="start(ticket)">开始维修</button><button :disabled="busy" class="secondary" @click="form={id:val(ticket,'id'),action:'dismiss',note:''}">驳回</button></template><button v-if="val(ticket,'status')==='PROCESSING'" :disabled="busy" @click="form={id:val(ticket,'id'),action:'resolve',note:'',restore:false}">完成维修</button></div></article></div><p v-if="loaded&&!tickets.length" class="empty">暂无报修记录。</p>
 </template>
</section>
</template>

