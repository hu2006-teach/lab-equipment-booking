<script setup>
import { computed,nextTick,onMounted,onUnmounted,ref } from 'vue'
import { request } from './api'
import OperationsPanel from './OperationsPanel.vue'
import UiIcon from './UiIcon.vue'
import EquipmentArt from './EquipmentArt.vue'
import AssetPanel from './AssetPanel.vue'
import ProjectModules from './ProjectModules.vue'
import AccountSettings from './AccountSettings.vue'
const user=ref(null),devices=ref([]),bookings=ref([]),username=ref(''),password=ref(''),tab=ref('devices'),keyword=ref(''),busy=ref(false),error=ref(''),notice=ref(''),form=ref(null),kind=ref('')
const initializing=ref(true)
const admin=computed(()=>user.value?.roles.includes('ROLE_ADMIN'))
const teacher=computed(()=>user.value?.roles.includes('ROLE_TEACHER'))
const teachers=ref([]),reminders=ref([]),slotDate=ref(''),slots=ref(null)
const scanEquipment=ref(new URLSearchParams(location.search).get('equipment'))
const roleLabel=computed(()=>admin.value?'实验室管理员':teacher.value?'审核教师':'学生')
let reminderTimer
const registering=ref(false),confirmPassword=ref('')
function switchAuth(){registering.value=!registering.value;password.value='';confirmPassword.value='';error.value='';notice.value=''}
async function register(){await act(async()=>{
  if(password.value!==confirmPassword.value)throw new Error('两次输入的密码不一致')
  const result=await json('/auth/register','POST',{username:username.value,password:password.value,confirmPassword:confirmPassword.value})
  username.value=result.username;password.value='';confirmPassword.value='';registering.value=false
},'注册成功，请使用刚设置的密码登录')}
const labels={AVAILABLE:'可预约',MAINTENANCE:'维护中',DISABLED:'停用',PENDING:'待审批',APPROVED:'已通过',REJECTED:'已驳回',CANCELLED:'已取消',IN_USE:'使用中',COMPLETED:'已完成'}
const category=ref('全部分类'), availability=ref('ALL')
const categories=computed(()=>['全部分类',...new Set(devices.value.map(d=>d.category))])
const filtered=computed(()=>devices.value.filter(d=>`${d.name} ${d.code} ${d.location} ${d.category}`.toLowerCase().includes(keyword.value.trim().toLowerCase())&&(category.value==='全部分类'||d.category===category.value)&&(availability.value==='ALL'||d.status===availability.value)))
const navItems=computed(()=>[
 {id:'overview',label:'数据工作台',icon:'grid'},
 {id:'devices',label:'设备资源',icon:'box'},
 {id:'ledger',label:'设备台账',icon:'book'},
 {id:'bookings',label:admin.value?'预约管理':'我的预约',icon:'calendar'},
 {id:'maintenance',label:admin.value?'报修与维护':'我的报修',icon:'tool'},
 ...(teacher.value?[{id:'teaching',label:'教师审核',icon:'shield'}]:[]),
 {id:'compliance',label:'提醒与违约',icon:'clock'},
 {id:'reports',label:'统计报表',icon:'grid'},
 ...(admin.value?[{id:'users',label:'角色管理',icon:'shield'}]:[]),
 {id:'account',label:'账号设置',icon:'shield'}
])
const currentNav=computed(()=>navItems.value.find(n=>n.id===tab.value))
const pageTitle=computed(()=>({overview:'实验室数据工作台',devices:'发现可用的实验设备',maintenance:'设备报修与维护',bookings:admin.value?'预约审批与使用管理':'我的预约记录',ledger:'设备台账与二维码',teaching:'学生预约审核',compliance:'超时提醒与违约记录',reports:'设备使用与预约报表',users:'学生、教师与管理员',account:'账号与密码设置'}[tab.value]))
const dateLabel=new Intl.DateTimeFormat('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long',timeZone:'Asia/Shanghai'}).format(new Date())
const tabDescription=computed(()=>({devices:'浏览实验资源，选择设备与时间段，安排下一次实验。',overview:'从预约到维护，掌握实验室的每一个关键动态。',maintenance:'提交设备故障，跟踪受理、维修与恢复使用。',bookings:'查看审批进度，在预约时段签到并登记设备归还。',ledger:'维护资产资料、查看借用状态并生成设备二维码标签。',teaching:'审核分配给你的学生申请，通过后交由管理员最终确认。',compliance:'及时处理超时待办，保留签到和归还的违约记录。',reports:'按日期查询预约和实际使用情况，并导出统计报表。',users:'为账号分配学生、教师和管理员角色。',account:'修改自己的登录账号和密码，保留角色与业务记录。'}[tab.value]))
function resetFilters(){keyword.value='';category.value='全部分类';availability.value='ALL'}
async function navigate(id){tab.value=id;form.value=null;notice.value='';error.value='';await nextTick();window.scrollTo({top:0,behavior:'instant'})}
const json=(path,method,data)=>request(path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
async function refresh(){
 user.value=await request('/auth/me')
 const [d,b,t,r]=await Promise.all([request('/equipment'),request(admin.value?'/admin/bookings':'/bookings'),request('/teachers'),request('/reminders')]);devices.value=d;bookings.value=b;teachers.value=t;reminders.value=r
 if(scanEquipment.value){const selected=d.find(x=>String(x.id)===scanEquipment.value);if(selected){resetFilters();keyword.value=selected.code;tab.value='devices';notice.value='已通过设备标签定位：'+selected.name}else error.value='二维码对应的设备不存在';scanEquipment.value=null}
 if(!navItems.value.some(n=>n.id===tab.value))tab.value='devices'
}
async function act(fn,msg=''){if(busy.value)return;busy.value=true;error.value='';notice.value='';try{await fn();notice.value=msg}catch(e){error.value=e.message}finally{busy.value=false}}
async function login(){await act(async()=>{await request('/auth/login',{method:'POST',body:new URLSearchParams({username:username.value,password:password.value})});password.value='';user.value=await request('/auth/me');await refresh();await nextTick();window.scrollTo({top:0,behavior:'instant'})})}
function accountChanged(newUsername){user.value=null;username.value=newUsername;password.value='';confirmPassword.value='';registering.value=false;form.value=null;devices.value=[];bookings.value=[];teachers.value=[];reminders.value=[];tab.value='devices';error.value='';notice.value='账号信息已更新，请使用新的账号和密码重新登录';nextTick(()=>window.scrollTo({top:0,behavior:'instant'}))}
async function logout(){await act(async()=>{await request('/auth/logout',{method:'POST'});user.value=null;form.value=null;devices.value=[];bookings.value=[];tab.value='devices'})}
async function open(type,value){
  kind.value=type;form.value={...value};slots.value=null;if(type==='booking'){form.value.teacherId=teachers.value.length===1?teachers.value[0].id:'';slotDate.value=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())};await nextTick()
  const panel=document.querySelector('main form.panel')
  panel?.scrollIntoView({behavior:window.matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth',block:'start'})
  panel?.querySelector('input,textarea,select')?.focus({preventScroll:true})
}
async function submit(){await act(async()=>{
  const f=form.value
  if(kind.value==='booking')await json('/bookings','POST',f)
  if(kind.value==='equipment')await json(f.id?`/admin/equipment/${f.id}`:'/admin/equipment',f.id?'PUT':'POST',f)
  if(kind.value==='review')await json(`/admin/bookings/${f.id}/review`,'POST',f)
  const wasBooking=kind.value==='booking';form.value=null;await refresh();if(wasBooking)tab.value='bookings'
},'操作成功')}
async function lookupSlots(){await act(async()=>{slots.value=await request(`/equipment/${form.value.equipmentId}/availability?date=${slotDate.value}`)})}
async function checkIn(b){await act(async()=>{await request(`/bookings/${b.id}/check-in`,{method:'POST'});await refresh()},'签到成功，已登记开始使用')}
async function returnMine(b){await act(async()=>{await request(`/bookings/${b.id}/return`,{method:'POST'});await refresh()},'设备已归还')}
async function change(b,action){await act(async()=>{await request(action==='cancel'?`/bookings/${b.id}/cancel`:`/admin/bookings/${b.id}/${action}`,{method:'POST'});await refresh()},'操作成功')}
const time=t=>t?t.replace('T',' ').slice(0,16):'—'
function teacherStage(b){return b.teacherDecision==='APPROVED'?(b.status==='PENDING'?'教师已通过，等待管理员确认':'教师已通过'):b.teacherDecision==='REJECTED'?'教师已驳回':b.status==='CANCELLED'?'未审核（预约已取消）':'待教师审核'}
function cancellable(b){return b.username===user.value?.username&&(b.status==='PENDING'||(b.status==='APPROVED'&&new Date(b.startTime+'+08:00')>new Date()))}
onMounted(async()=>{try{user.value=await request('/auth/me');await refresh()}catch(e){if(e.status!==401)error.value='无法连接服务，请启动后端'}finally{initializing.value=false}reminderTimer=setInterval(async()=>{if(user.value){try{reminders.value=await request('/reminders')}catch{}}},60000)})
onUnmounted(()=>clearInterval(reminderTimer))
</script>
<template>
<a class="skip-link" href="#main-content">跳到主要内容</a>
<div class="layout" :class="{'auth-layout':!user}">
<aside v-if="user" class="sidebar">
 <div class="brand"><div class="brand-symbol"><UiIcon name="box" :size="25"/></div><div><strong>研序 <span>LabSpace</span></strong><small>实验室设备管理平台</small></div></div>
 <p class="nav-caption">工作空间</p>
 <nav aria-label="主导航"><button v-for="item in navItems" :key="item.id" class="nav-item" :class="{active:tab===item.id}" :aria-current="tab===item.id?'page':undefined" @click="navigate(item.id)"><UiIcon :name="item.icon"/><span>{{item.label}}</span><span v-if="item.id==='bookings'&&bookings.filter(b=>b.status==='PENDING').length" class="nav-count" aria-hidden="true">{{bookings.filter(b=>b.status==='PENDING').length}}</span><UiIcon v-else-if="tab===item.id" name="chevron" :size="14"/></button></nav>
 <div class="sidebar-guide"><span class="guide-icon"><UiIcon name="book"/></span><strong>有序管理，专注探索</strong><p>预约 · 审批 · 使用 · 归还<br>让实验资源发挥更多价值</p></div>
 <div class="sidebar-profile"><span class="avatar">{{user.username.slice(0,1).toUpperCase()}}</span><div><strong>{{user.username}}</strong><small>{{roleLabel}}</small></div><span class="profile-dot" title="已登录"></span></div>
</aside>
<main id="main-content" tabindex="-1"><header v-if="user" class="topbar"><div class="breadcrumb">工作空间 <UiIcon name="chevron" :size="13"/><strong>{{currentNav.label}}</strong></div><div class="header-right"><span class="date-label">{{dateLabel}}</span><span class="role-label"><UiIcon name="shield" :size="14"/>{{admin?'管理端':teacher?'教师端':'学生端'}}</span><button class="logout-button" :disabled="busy" @click="logout"><UiIcon name="logout" :size="16"/><span>{{user.username}} · 退出</span></button></div></header><div class="page-content" :class="{'auth-content':!user}"><p v-if="error" class="error" role="alert">{{error}}</p><p v-if="notice" class="success" role="status">{{notice}}</p>
<section v-if="initializing" class="initial-loading" role="status" aria-label="正在加载工作空间"><div class="skeleton-line"></div><div class="skeleton-line"></div><div class="loading-tiles"><span></span><span></span><span></span></div><p>正在加载工作空间…</p></section>
<section v-else-if="!user" class="auth-scene"><div class="auth-story"><div class="brand"><div class="brand-symbol"><UiIcon name="box" :size="25"/></div><div><strong>研序 <span>LabSpace</span></strong><small>实验室设备管理平台</small></div></div><div class="auth-story-body"><h2>让实验有序，<br>让探索<span>自由发生。</span></h2><p>连接设备与研究，让预约更便捷、协作更顺畅。<br>从一个想法出发，到下一次发现。</p><div class="auth-art"><EquipmentArt :variant="0"/></div><div class="auth-features"><span><UiIcon name="calendar" :size="17"/>在线预约</span><span><UiIcon name="shield" :size="17"/>规范审批</span><span><UiIcon name="tool" :size="17"/>设备维护</span></div></div><p class="auth-footnote">LABSPACE · MAKE ROOM FOR DISCOVERY</p></div><div class="auth-form-area"><div class="login-card"><h1>{{registering?'注册学生账号':'登录实验室平台'}}</h1><p class="muted">{{registering?'设置学生账号和密码。教师和管理员由管理员授权。':'使用自己的账号登录；首次使用可以免费注册。'}}</p><form @submit.prevent="registering?register():login()"><label for="username">账号</label><input id="username" v-model="username" autocomplete="username" required :maxlength="registering?32:50" :minlength="registering?4:undefined" :pattern="registering?'[A-Za-z][A-Za-z0-9_]{3,31}':undefined"><small v-if="registering" class="muted">4—32位字母、数字或下划线，以字母开头；账号统一保存为小写。</small><label for="password">密码</label><input id="password" v-model="password" type="password" :autocomplete="registering?'new-password':'current-password'" required :minlength="registering?8:undefined" :maxlength="registering?64:undefined"><small v-if="registering" class="muted">8—64个字符；建议使用字母、数字和符号组合。</small><template v-if="registering"><label for="confirm-password">确认密码</label><input id="confirm-password" v-model="confirmPassword" type="password" autocomplete="new-password" required minlength="8" maxlength="64"></template><button :disabled="busy">{{busy?'处理中…':registering?'注册账号':'登录'}}</button><button type="button" class="secondary" :disabled="busy" @click="switchAuth">{{registering?'已有账号，返回登录':'没有账号？立即注册'}}</button></form><div class="login-security"><UiIcon name="shield" :size="15"/> 安全登录 · 专注你的下一次实验</div></div></div></section>
<template v-else>
<div v-if="reminders.length" class="reminder-banner"><span>有 {{reminders.length}} 条超时待办，请及时处理。</span><button class="secondary" @click="navigate('compliance')">查看超时记录</button></div>
<section class="workspace-hero" :class="'hero-'+tab"><div class="hero-copy"><h1>{{pageTitle}}</h1><p>{{tabDescription}}</p><div class="hero-meta"><span><UiIcon name="clock" :size="14"/> 北京时间 UTC+8</span><span><UiIcon name="shield" :size="14"/> {{admin?'全平台管理视图':'个人工作空间'}}</span></div></div><div class="heading-action" v-if="tab==='devices'"><button v-if="admin" @click="open('equipment',{code:'',name:'',category:'',location:'',status:'AVAILABLE'})"><UiIcon name="plus" :size="17"/>新增设备</button></div></section>
<div v-if="tab==='devices'||tab==='bookings'" class="stats"><div><span class="stat-icon accent"><UiIcon name="box" :size="23"/></span><div><span>设备资源总数</span><strong>{{devices.length}}<small>台</small></strong></div><span class="stat-label">已登记</span></div><div><span class="stat-icon green"><UiIcon name="check" :size="23"/></span><div><span>当前状态可用</span><strong>{{devices.filter(x=>x.status==='AVAILABLE').length}}<small>台</small></strong></div><span class="stat-label">可申请</span></div><div><span class="stat-icon amber"><UiIcon name="clock" :size="23"/></span><div><span>{{admin?'待审批预约':'我的待审批'}}</span><strong>{{bookings.filter(x=>x.status==='PENDING').length}}<small>条</small></strong></div><span class="stat-label">待处理</span></div></div>
<form v-if="form" class="panel" @submit.prevent="submit"><h2>{{kind==='booking'?'提交预约':kind==='equipment'?'维护设备':form.approve?'通过预约':'驳回预约'}}</h2>
<template v-if="kind==='booking'"><p>{{form.equipmentName}}</p><div class="slot-query"><label>查询日期<input v-model="slotDate" type="date" required></label><button type="button" class="secondary" :disabled="busy||!slotDate" @click="lookupSlots">查看已占时段</button></div><div v-if="slots" class="slot-results"><p class="muted">{{slots.date}} · 仅显示已确认预约，不包含待审批申请</p><p v-for="(slot,i) in slots.slots" :key="i">{{time(slot.startTime)}} 至 {{time(slot.endTime)}} · {{labels[slot.status]}}</p><p v-if="!slots.slots.length" class="muted">当日暂无已确认占用，请以提交和审批时的冲突校验为准。</p></div><label v-if="!admin&&!teacher">审核教师<select v-model="form.teacherId" aria-label="审核教师" required><option value="" disabled>请选择审核教师</option><option v-for="t in teachers" :key="t.id" :value="t.id">{{t.username}}</option></select></label><p v-if="!admin&&!teacher&&!teachers.length" class="error">暂无可选教师，请联系管理员设置教师账号。</p><label>开始时间<input v-model="form.startTime" type="datetime-local" required></label><label>结束时间<input v-model="form.endTime" type="datetime-local" required></label><label>实验用途<textarea v-model="form.purpose" required maxlength="500" rows="3"></textarea></label></template>
<template v-else-if="kind==='equipment'"><label>设备编号<input v-model="form.code" maxlength="50" required></label><label>设备名称<input v-model="form.name" maxlength="100" required></label><label>分类<input v-model="form.category" maxlength="100" required></label><label>位置<input v-model="form.location" maxlength="100" required></label><label>状态<select v-model="form.status" required><option value="AVAILABLE">可预约</option><option value="MAINTENANCE">维护中</option><option value="DISABLED">停用</option></select></label></template>
<label v-else>审批意见<textarea v-model="form.note" :required="!form.approve" maxlength="500" rows="3"></textarea></label><div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" @click="form=null">关闭</button></div></form>
<section v-if="tab==='devices'" class="equipment-section"><div class="filter-panel"><div class="toolbar"><div class="search-field"><UiIcon name="search" :size="18"/><label for="search" class="sr-only">检索设备</label><input id="search" v-model="keyword" placeholder="搜索设备名称、编号或实验室…"></div><label class="status-filter"><UiIcon name="filter" :size="17"/><select v-model="availability" aria-label="设备状态筛选"><option value="ALL">全部状态</option><option value="AVAILABLE">可预约</option><option value="MAINTENANCE">维护中</option><option value="DISABLED">停用</option></select></label></div><div class="category-tabs" aria-label="设备分类"><button v-for="c in categories" :key="c" :class="{selected:category===c}" :aria-pressed="category===c" @click="category=c">{{c}}</button></div></div><div class="cards"><article v-for="d in filtered" :key="d.id" class="equipment-card"><div class="equipment-visual" :class="'visual-'+((d.id-1)%3)"><span class="equipment-category">{{d.category}}</span><span :class="['badge',d.status]">{{labels[d.status]}}</span><EquipmentArt :variant="d.id-1"/></div><div class="equipment-body"><span class="code">{{d.code}}</span><h2>{{d.name}}</h2><p class="location"><UiIcon name="pin" :size="15"/>{{d.location}}</p><div class="equipment-footer"><button :disabled="busy||d.status!=='AVAILABLE'" @click="open('booking',{equipmentId:d.id,equipmentName:d.name,startTime:'',endTime:'',purpose:''})">申请预约<UiIcon name="arrow" :size="16"/></button><button v-if="admin" class="secondary" @click="open('equipment',d)">编辑</button></div></div></article></div><div v-if="!filtered.length" class="empty"><UiIcon name="search" :size="32"/><h2>没有找到匹配的设备</h2><p>试试其他关键词，或调整分类与状态筛选。</p><button class="secondary" @click="resetFilters">清除筛选</button></div><p class="list-footnote">共 {{filtered.length}} 台设备 · 几何图形表示设备分类，具体信息以设备资料为准</p></section>
<OperationsPanel v-if="tab==='overview'||tab==='maintenance'" :key="tab" :mode="tab" :admin="admin" :devices="devices" @updated="act(refresh)"/><AccountSettings v-else-if="tab==='account'" :user="user" @changed="accountChanged"/><AssetPanel v-else-if="tab==='ledger'" :admin="admin" :devices="devices" @reserve="asset=>open('booking',{equipmentId:asset.id,equipmentName:asset.name,startTime:'',endTime:'',purpose:''})" @updated="act(refresh)"/><ProjectModules v-else-if="['teaching','compliance','reports','users'].includes(tab)" :key="tab" :mode="tab" :admin="admin" :teacher="teacher" @updated="act(refresh)"/><section v-else-if="tab==='bookings'"><div class="section-heading"><div><h2>{{admin?'预约记录':'我的预约'}} <span>{{bookings.length}}</span></h2><p>预约时间均为北京时间，审批通过后由管理员登记领用及归还。</p></div><button class="secondary" :disabled="busy" @click="act(refresh)"><UiIcon name="refresh" :size="16"/>刷新记录</button></div><div class="records"><article v-for="b in bookings" :key="b.id"><div class="card-top"><span class="code">预约 #{{b.id}} · {{b.username}}</span><span :class="['badge',b.status]">{{labels[b.status]}}</span></div><h2>{{b.equipmentName}}</h2><p class="booking-time"><UiIcon name="calendar" :size="16"/>{{time(b.startTime)}} <span>至</span> {{time(b.endTime)}}</p><p class="muted">用途：{{b.purpose}}</p><p v-if="b.teacherName" class="muted">教师审核：{{b.teacherName}} · {{teacherStage(b)}} · {{b.teacherNote||'无附加意见'}}</p><p v-if="b.reviewer" class="muted">审批：{{b.reviewer}} · {{time(b.reviewedAt)}} · {{b.reviewNote||'无附加意见'}}</p><p v-if="b.usedAt" class="muted">领用 {{time(b.usedAt)}} / 归还 {{time(b.returnedAt)}}</p><div class="actions"><template v-if="admin&&b.status==='PENDING'"><button :disabled="busy||(b.teacherDecision&&b.teacherDecision!=='APPROVED')" @click="open('review',{id:b.id,approve:true,note:''})">通过</button><button class="secondary" :disabled="busy" @click="open('review',{id:b.id,approve:false,note:''})">驳回</button></template><button v-if="admin&&b.status==='APPROVED'" :disabled="busy" @click="change(b,'use')">登记领用</button><button v-if="admin&&b.status==='IN_USE'" :disabled="busy" @click="change(b,'return')">确认归还</button><button v-if="!admin&&b.username===user.username&&b.status==='APPROVED'" :disabled="busy" @click="checkIn(b)">签到使用</button><button v-if="!admin&&b.username===user.username&&b.status==='IN_USE'" :disabled="busy" @click="returnMine(b)">归还设备</button><button v-if="cancellable(b)" class="secondary" :disabled="busy" @click="change(b,'cancel')">取消预约</button></div></article></div><p v-if="!bookings.length" class="empty">暂无预约，可前往设备资源提交申请。</p></section>
</template><footer v-if="user" class="page-footer"><span>研序 LabSpace</span><span>让设备高效流转，让研究持续发生。</span></footer></div></main></div>
</template>
