<script setup>
import {onMounted,ref} from 'vue'
import BookingTimeline from './BookingTimeline.vue'
import {useInlineForm} from './useInlineForm'
import {request} from './api'
const props=defineProps({mode:String,admin:Boolean,teacher:Boolean})
const emit=defineEmits(['updated'])
const rows=ref([]),report=ref(null),busy=ref(false),error=ref(''),message=ref('')
const {form,formPanel,openForm,closeForm}=useInlineForm()
const today=()=>new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())
const from=ref(today().slice(0,8)+'01'),to=ref(today())
const labels={STUDENT:'学生',USER:'学生',TEACHER:'教师',ADMIN:'管理员',PENDING:'待审批',APPROVED:'已通过',REJECTED:'已驳回',CANCELLED:'已取消',IN_USE:'使用中',COMPLETED:'已完成',OPEN:'待处理',RESOLVED:'已处理',WAIVED:'已豁免',NO_SHOW:'未按时签到',OVERDUE_RETURN:'超时未归还'}
const time=x=>x?String(x).replace('T',' ').slice(0,16):'—'
const write=(path,method,data)=>request(path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
async function run(fn){if(busy.value)return;busy.value=true;error.value='';message.value='';try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}}
async function load(){
 if(props.mode==='reports')report.value=await request(`/reports?from=${from.value}&to=${to.value}`)
 else rows.value=await request(props.mode==='teaching'?'/teacher/bookings':'/violations')
}
async function save(){await run(async()=>{
 const f=form.value
 if(props.mode==='teaching')await write(`/teacher/bookings/${f.id}/review`,'POST',f)
 if(props.mode==='compliance')await write(`/admin/violations/${f.id}/waive`,'PUT',{note:f.note})
 form.value=null;await load();message.value='操作已保存';emit('updated')
});if(!form.value)await closeForm()}
async function exportCsv(){await run(async()=>{
 const response=await fetch(`/api/reports/export.csv?from=${from.value}&to=${to.value}`,{credentials:'same-origin'})
 if(!response.ok)throw new Error('导出失败，请检查日期范围和登录状态')
 const url=URL.createObjectURL(await response.blob()),link=document.createElement('a');link.href=url;link.download=`设备统计-${from.value}-${to.value}.csv`;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
})}
onMounted(()=>run(load))
</script>
<template>
<section class="project-module" :aria-busy="busy">
 <p v-if="error" role="alert" class="error">{{error}}</p><p v-if="message" role="status" class="success">{{message}}</p>
 <div v-if="mode!=='reports'" class="module-toolbar"><button class="secondary" :disabled="busy" @click="run(load)">刷新数据</button></div>
 <template v-if="mode==='reports'">
  <form class="report-filters" @submit.prevent="run(load)"><label>开始日期<input v-model="from" type="date" required></label><label>结束日期<input v-model="to" type="date" required></label><button :disabled="busy">查询报表</button><button type="button" class="secondary" :disabled="busy||!report||from!==report.from||to!==report.to" @click="exportCsv">导出 CSV</button></form>
  <template v-if="report">
   <div class="report-summary">
    <div class="summary-heading"><h2>{{report.scope==='ALL'?'全平台设备汇总':'个人使用汇总'}}</h2><p><time :datetime="report.from">{{report.from}}</time> 至 <time :datetime="report.to">{{report.to}}</time> · 北京时间</p></div>
    <div class="ops-metrics"><article><span>预约申请</span><strong>{{report.bookingCount}}</strong></article><article><span>实际使用小时</span><strong>{{report.actualUsageHours}}</strong></article><article><span>{{report.scope==='ALL'?'设备使用率':'个人使用占容量比'}}</span><strong>{{report.utilizationPercent}}<small>%</small></strong></article><article><span>违约记录</span><strong>{{report.violationCount}}</strong></article></div>
   </div>
   <details class="report-definition"><summary>统计口径</summary><p class="muted">{{report.utilizationDefinition}}</p><p class="muted">已观察 {{report.observationHours}} 小时；设备容量 {{report.capacityHours}} 台时；已批准预约时长 {{report.reservedHours}} 小时。预约时长与实际使用时长分别计算。</p></details>
   <div class="table-scroll" tabindex="0" role="region" aria-label="设备使用统计明细"><table class="report-table"><caption>各设备预约与使用统计</caption><thead><tr><th scope="col">设备</th><th scope="col">分类</th><th scope="col">预约数</th><th scope="col">预约小时</th><th scope="col">使用小时</th><th scope="col">使用率</th></tr></thead><tbody><tr v-for="e in report.equipment" :key="e.equipmentId"><td><strong>{{e.name}}</strong><small>{{e.code}}</small></td><td>{{e.category}}</td><td>{{e.bookingCount}}</td><td>{{e.reservedHours}}</td><td>{{e.actualUsageHours}}</td><td><div class="usage-value">{{e.utilizationPercent}}%<span aria-hidden="true"><i :style="{width:Math.min(100,Math.max(0,e.utilizationPercent))+'%'}"></i></span></div></td></tr><tr v-if="!report.equipment.length"><td colspan="6" class="empty-stat">暂无设备统计。</td></tr></tbody></table></div>
   <article class="report-status"><h2>预约状态分布</h2><div v-for="row in report.bookingCounts" :key="row.status" class="category-row"><span>{{labels[row.status]||row.status}}</span><strong>{{row.total}}</strong></div><p v-if="!report.bookingCounts.length" class="muted">该日期范围暂无预约记录。</p></article>
  </template>
 </template>
 <template v-else>
  <p class="muted" v-if="mode==='users'">新注册账号默认为学生。教师和管理员由管理员授权，角色调整在下一次请求生效。</p>
  <p class="muted" v-if="mode==='compliance'">超过预约结束时间仍未签到，记为未按时签到；实际归还晚于预约结束，保留超时归还记录。已归还或豁免不会删除历史记录。</p>
  <form v-if="form" ref="formPanel" class="panel" @submit.prevent="save"><h2>{{mode==='teaching'?(form.approve?'教师审核通过':'教师驳回'):'违约记录豁免'}}</h2>
   <label>{{mode==='compliance'?'豁免原因':'审核意见'}}<textarea v-model="form.note" :required="mode==='compliance'||!form.approve" maxlength="500" rows="3"></textarea></label>
   <div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" :disabled="busy" @click="closeForm">关闭</button></div>
  </form>
  <div class="records"><article tabindex="-1" v-for="r in rows" :key="r.id"><div class="card-top"><span class="code">{{mode==='teaching'?'预约 #'+r.id:'违约 #'+r.id+' · 预约 #'+r.bookingId}} · {{r.username}}</span><span class="badge" :class="r.status">{{labels[r.status]}}</span></div><h2>{{r.equipmentName}}</h2>
   <template v-if="mode==='teaching'"><p class="booking-time">{{time(r.startTime)}} 至 {{time(r.endTime)}}</p><p>实验用途：{{r.purpose}}</p><BookingTimeline :booking="r"/><div v-if="r.status==='PENDING'&&r.teacherDecision==='PENDING'" class="actions"><button :disabled="busy" @click="openForm($event,{id:r.id,approve:true,note:''})">教师通过</button><button class="secondary" :disabled="busy" @click="openForm($event,{id:r.id,approve:false,note:''})">教师驳回</button></div></template>
   <template v-else><p>{{labels[r.kind]}} · 超时 {{r.minutesLate}} 分钟</p><p class="muted">发现 {{time(r.detectedAt)}} · 处理 {{time(r.resolvedAt)}}</p><p v-if="r.note">处理说明：{{r.note}}</p><button v-if="admin&&r.status!=='WAIVED'" class="secondary" :disabled="busy" @click="openForm($event,{id:r.id,note:''})">豁免记录</button></template>
  </article></div>
  <p v-if="!busy&&!rows.length" class="empty">{{mode==='teaching'?'暂无分配给你的预约。学生选择你为审核教师后，申请会出现在这里。':'暂无记录。'}}</p>
 </template>
</section>
</template>

<style scoped>
.report-filters { border: 0; border-radius: 0; background: transparent; padding: 0; gap: 10px; }
.report-filters label { color: var(--muted); }
.report-summary { padding: clamp(18px,2.3vw,32px); border: 1px solid #c7d7ca; border-radius: 20px; background: radial-gradient(ellipse at 95% 0%, #e4eddf, transparent 65%),#f3f6ef; }
.summary-heading { display: flex; flex-wrap: wrap; align-items: baseline; justify-content: space-between; gap: 6px 18px; }
.summary-heading h2 { margin: 0; font-size: 20px; color: #183c33; letter-spacing: -.035em; }
.summary-heading p { margin: 0; color: #4e6558; font-size: 12px; font-variant-numeric: tabular-nums; }
.ops-metrics { display: grid; grid-template-columns: repeat(4,minmax(0,1fr)); gap: 0; margin: 22px 0 0; padding-top: 19px; border-top: 1px solid #cbd9ce; }
.ops-metrics article { display: flex; flex-direction: column; justify-content: space-between; min-width: 0; gap: 7px; padding: 0 clamp(12px,1.8vw,28px); border: 0; border-radius: 0; background: transparent; box-shadow: none; }
.ops-metrics article + article { border-left: 1px solid #cbd9ce; }
.ops-metrics article:first-child { padding-left: 0; }
.ops-metrics span { color: #4e6558; }
.ops-metrics strong { color: #153d33; font-size: clamp(26px,3.3vw,50px); font-weight: 550; letter-spacing: -.055em; overflow-wrap: anywhere; }
.ops-metrics small { font-size: .53em; font-weight: 500; margin-left: 3px; }
.report-definition { margin: 9px 0 24px; padding-inline: 4px; border: 0; border-radius: 0; background: transparent; }
.report-definition summary { width: fit-content; padding: 10px 0; font-size: 13px; }
.report-definition p { margin: 3px 0 8px; }
.table-scroll { border-radius: 18px; }
.report-table caption { padding: 19px 20px; color: var(--primary); font-size: 19px; font-weight: 650; letter-spacing: -.03em; }
.report-table th { background: #f0f3ed; }
.report-table tbody tr:hover { background: #f5f7f2; }
.report-table td { font-variant-numeric: tabular-nums; }
.report-table td:first-child strong { font-size: 15px; }
.report-table td:first-child small { margin-top: 2px; color: var(--muted); font-variant-numeric: tabular-nums; }
.usage-value { display: inline-grid; justify-items: end; gap: 5px; }
.usage-value span { display: block; width: 48px; height: 3px; border-radius: 3px; background: #deeadf; }
.usage-value i { display: block; height: 100%; border-radius: inherit; background: #61957d; }
.report-table td.empty-stat { color: var(--muted); text-align: center; padding: 22px 12px; }
.report-status { border-radius: 18px; }
.report-status h2 { font-size: 19px; letter-spacing: -.03em; }
.report-status .category-row { color: var(--primary); font-size: 14px; }
@media (max-width: 700px) {
 .ops-metrics { grid-template-columns: repeat(2,minmax(0,1fr)); row-gap: 19px; }
 .ops-metrics article:nth-child(odd) { padding-left: 0; border-left: 0; }
}
</style>
