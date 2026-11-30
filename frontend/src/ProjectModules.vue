<script setup>
import {onMounted,ref} from 'vue'
import {request} from './api'
const props=defineProps({mode:String,admin:Boolean,teacher:Boolean})
const emit=defineEmits(['updated'])
const rows=ref([]),report=ref(null),busy=ref(false),error=ref(''),message=ref(''),form=ref(null)
const today=()=>new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())
const from=ref(today().slice(0,8)+'01'),to=ref(today())
const labels={STUDENT:'学生',USER:'学生',TEACHER:'教师',ADMIN:'管理员',PENDING:'待审批',APPROVED:'已通过',REJECTED:'已驳回',CANCELLED:'已取消',IN_USE:'使用中',COMPLETED:'已完成',OPEN:'待处理',RESOLVED:'已处理',WAIVED:'已豁免',NO_SHOW:'未按时签到',OVERDUE_RETURN:'超时未归还'}
const time=x=>x?String(x).replace('T',' ').slice(0,16):'—'
const write=(path,method,data)=>request(path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
async function run(fn){if(busy.value)return;busy.value=true;error.value='';message.value='';try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}}
async function load(){
 if(props.mode==='reports')report.value=await request(`/reports?from=${from.value}&to=${to.value}`)
 else rows.value=await request(props.mode==='teaching'?'/teacher/bookings':props.mode==='users'?'/admin/users':'/violations')
}
async function save(){await run(async()=>{
 const f=form.value
 if(props.mode==='teaching')await write(`/teacher/bookings/${f.id}/review`,'POST',f)
 if(props.mode==='users')await write(`/admin/users/${f.id}/role`,'PUT',{role:f.role})
 if(props.mode==='compliance')await write(`/admin/violations/${f.id}/waive`,'PUT',{note:f.note})
 form.value=null;await load();message.value='操作已保存';emit('updated')
})}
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
 <div class="module-toolbar"><button class="secondary" :disabled="busy" @click="run(load)">刷新数据</button></div>
 <template v-if="mode==='reports'">
  <form class="report-filters" @submit.prevent="run(load)"><label>开始日期<input v-model="from" type="date" required></label><label>结束日期<input v-model="to" type="date" required></label><button :disabled="busy">查询报表</button><button type="button" class="secondary" :disabled="busy||!report||from!==report.from||to!==report.to" @click="exportCsv">导出 CSV</button></form>
  <template v-if="report">
   <p class="muted">{{report.scope==='ALL'?'全平台设备汇总':'个人使用汇总'}} · {{report.from}} 至 {{report.to}} · 北京时间</p>
   <div class="ops-metrics"><article><span>预约申请</span><strong>{{report.bookingCount}}</strong></article><article><span>实际使用小时</span><strong>{{report.actualUsageHours}}</strong></article><article><span>{{report.scope==='ALL'?'设备使用率':'个人使用占容量比'}}</span><strong>{{report.utilizationPercent}}%</strong></article><article><span>违约记录</span><strong>{{report.violationCount}}</strong></article></div>
   <article><h2>统计口径</h2><p class="muted">{{report.utilizationDefinition}}</p><p class="muted">已观察 {{report.observationHours}} 小时；设备容量 {{report.capacityHours}} 台时；已批准预约时长 {{report.reservedHours}} 小时。预约时长与实际使用时长分别计算。</p></article>
   <div class="table-scroll"><table><caption>各设备预约与使用统计</caption><thead><tr><th scope="col">设备</th><th scope="col">分类</th><th scope="col">预约数</th><th scope="col">预约小时</th><th scope="col">使用小时</th><th scope="col">使用率</th></tr></thead><tbody><tr v-for="e in report.equipment" :key="e.equipmentId"><td><strong>{{e.name}}</strong><small>{{e.code}}</small></td><td>{{e.category}}</td><td>{{e.bookingCount}}</td><td>{{e.reservedHours}}</td><td>{{e.actualUsageHours}}</td><td>{{e.utilizationPercent}}%</td></tr></tbody></table></div>
   <article class="report-status"><h2>预约状态分布</h2><div v-for="row in report.bookingCounts" :key="row.status" class="category-row"><span>{{labels[row.status]||row.status}}</span><strong>{{row.total}}</strong></div><p v-if="!report.bookingCounts.length" class="muted">该日期范围暂无预约记录。</p></article>
  </template>
 </template>
 <template v-else>
  <p class="muted" v-if="mode==='teaching'">只显示分配给你的学生申请。教师审核通过后，仍需管理员最终确认。</p>
  <p class="muted" v-if="mode==='users'">新注册账号默认为学生。教师和管理员由管理员授权，角色调整在下一次请求生效。</p>
  <p class="muted" v-if="mode==='compliance'">超过预约结束时间仍未签到，记为未按时签到；实际归还晚于预约结束，保留超时归还记录。已归还或豁免不会删除历史记录。</p>
  <form v-if="form" class="panel" @submit.prevent="save"><h2>{{mode==='teaching'?(form.approve?'教师审核通过':'教师驳回'):mode==='users'?'调整账号角色':'违约记录豁免'}}</h2>
   <label v-if="mode==='users'">角色<select v-model="form.role" aria-label="角色" required><option value="STUDENT">学生</option><option value="TEACHER">教师</option><option value="ADMIN">管理员</option></select></label>
   <label v-else>{{mode==='compliance'?'豁免原因':'审核意见'}}<textarea v-model="form.note" :required="mode==='compliance'||!form.approve" maxlength="500" rows="3"></textarea></label>
   <div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" :disabled="busy" @click="form=null">关闭</button></div>
  </form>
  <div v-if="mode==='users'" class="table-scroll"><table><caption>账号角色管理</caption><thead><tr><th scope="col">账号</th><th scope="col">角色</th><th scope="col">状态</th><th scope="col">操作</th></tr></thead><tbody><tr v-for="r in rows" :key="r.id"><td>{{r.username}}</td><td>{{labels[r.role]||r.role}}</td><td>{{r.enabled?'启用':'停用'}}</td><td><button class="secondary" @click="form={id:r.id,role:r.role==='USER'?'STUDENT':r.role}">调整角色</button></td></tr></tbody></table></div>
  <div v-else class="records"><article v-for="r in rows" :key="r.id"><div class="card-top"><span class="code">{{mode==='teaching'?'预约 #'+r.id:'违约 #'+r.id+' · 预约 #'+r.bookingId}} · {{r.username}}</span><span class="badge" :class="mode==='teaching'?r.teacherDecision:r.status">{{labels[mode==='teaching'?r.teacherDecision:r.status]}}</span></div><h2>{{r.equipmentName}}</h2>
   <template v-if="mode==='teaching'"><p class="booking-time">{{time(r.startTime)}} 至 {{time(r.endTime)}}</p><p>实验用途：{{r.purpose}}</p><p v-if="r.teacherNote" class="muted">审核意见：{{r.teacherNote}}</p><div v-if="r.status==='PENDING'&&r.teacherDecision==='PENDING'" class="actions"><button :disabled="busy" @click="form={id:r.id,approve:true,note:''}">教师通过</button><button class="secondary" :disabled="busy" @click="form={id:r.id,approve:false,note:''}">教师驳回</button></div><p v-else class="muted">当前预约：{{labels[r.status]}}</p></template>
   <template v-else><p>{{labels[r.kind]}} · 超时 {{r.minutesLate}} 分钟</p><p class="muted">发现 {{time(r.detectedAt)}} · 处理 {{time(r.resolvedAt)}}</p><p v-if="r.note">处理说明：{{r.note}}</p><button v-if="admin&&r.status!=='WAIVED'" class="secondary" @click="form={id:r.id,note:''}">豁免记录</button></template>
  </article></div>
  <p v-if="!busy&&!rows.length" class="empty">{{mode==='teaching'?'暂无分配给你的预约。学生选择你为审核教师后，申请会出现在这里。':'暂无记录。'}}</p>
 </template>
</section>
</template>
