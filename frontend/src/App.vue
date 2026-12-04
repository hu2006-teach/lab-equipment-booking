<script setup>
import { computed,nextTick,onMounted,onUnmounted,ref } from 'vue'
import { request } from './api'
import OperationsPanel from './OperationsPanel.vue'
import UiIcon from './UiIcon.vue'
import AuthArtwork from './AuthArtwork.vue'
import BookingTimeline from './BookingTimeline.vue'
import EquipmentArt from './EquipmentArt.vue'
import AssetPanel from './AssetPanel.vue'
import ProjectModules from './ProjectModules.vue'
import MemberAdmin from './MemberAdmin.vue'
import RecoverAccount from './RecoverAccount.vue'
import AccountSettings from './AccountSettings.vue'
const user=ref(null),devices=ref([]),bookings=ref([]),username=ref(''),password=ref(''),tab=ref('devices'),keyword=ref(''),busy=ref(false),error=ref(''),notice=ref(''),form=ref(null),kind=ref('')
const initializing=ref(true)
const admin=computed(()=>user.value?.roles.includes('ROLE_ADMIN'))
const admitted=computed(()=>user.value?.membership?.state==='APPROVED')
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
},'注册申请已提交，请登录查看审核结果')}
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
 {id:'reports',label:'统计报表',icon:'chart'},
 ...(admin.value?[{id:'users',label:'成员管理',icon:'users'}]:[]),
 {id:'account',label:'账号设置',icon:'settings'}
])
const currentNav=computed(()=>navItems.value.find(n=>n.id===tab.value))
const pageTitle=computed(()=>({overview:'实验室数据工作台',devices:'设备资源',maintenance:'设备报修与维护',bookings:admin.value?'预约审批与使用管理':'我的预约记录',ledger:'设备台账与二维码',teaching:'学生预约审核',compliance:'超时提醒与违约记录',reports:'设备使用与预约报表',users:'学生、教师与管理员',account:'账号与密码设置'}[tab.value]))
const dateLabel=new Intl.DateTimeFormat('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long',timeZone:'Asia/Shanghai'}).format(new Date())
const tabDescription=computed(()=>({maintenance:'提交设备故障，跟踪受理、维修与恢复使用。',bookings:'查看审批进度，在预约时段签到并登记设备归还。',ledger:'维护资产资料、查看借用状态并生成设备二维码标签。',teaching:'审核分配给你的学生申请，通过后交由管理员最终确认。',compliance:'及时处理超时待办，保留签到和归还的违约记录。',reports:'按日期查询预约和实际使用情况，并导出统计报表。',users:'核验新成员、分配角色，处理账号恢复和停用。',account:'修改自己的登录账号和密码，保留角色与业务记录。'}[tab.value]))
function documentSearch() { document.getElementById('search')?.focus() }
function plateVariant(category) {
  if (/光学|显微/.test(category)) return 1
  if (/电子|电气|信号/.test(category)) return 0
  if (/测量|计量|称量|分析/.test(category)) return 2
  return 3
}
const categoryPlates = ['/plate-signal.webp', '/plate-optics.webp', '/plate-measure.webp']
const catalogTotals = computed(() => [
  { label: '设备总数', value: devices.value.length, unit: '台', icon: 'box' },
  { label: '可预约设备', value: devices.value.filter(d => d.status === 'AVAILABLE').length, unit: '台', icon: 'check' },
  { label: admin.value ? '待审批预约' : '我的待审批', value: bookings.value.filter(b => b.status === 'PENDING').length, unit: '条', icon: 'clock' }
])
function resetFilters(){keyword.value='';category.value='全部分类';availability.value='ALL'}
const menuOpen = ref(false)
const menuToggle = ref(null)
const mainContent = ref(null)
function closeMenu() {
  if (!menuOpen.value) return
  menuOpen.value = false
  menuToggle.value?.focus()
}
function backToTop() {
  mainContent.value?.focus({ preventScroll: true })
  window.scrollTo({ top: 0, behavior: 'instant' })
}
async function navigate(id) {
  tab.value = id
  menuOpen.value = false
  form.value = null
  notice.value = ''
  error.value = ''
  await nextTick()
  backToTop()
}
const json=(path,method,data)=>request(path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
async function refresh(){
 user.value=await request('/auth/me')
 if(!navItems.value.some(n=>n.id===tab.value)){tab.value='devices';form.value=null}
 if(!admitted.value){devices.value=[];bookings.value=[];teachers.value=[];reminders.value=[];return}
 const [d,b,t,r]=await Promise.all([request('/equipment'),request(admin.value?'/admin/bookings':'/bookings'),request('/teachers'),request('/reminders')]);devices.value=d;bookings.value=b;teachers.value=t;reminders.value=r
 if(scanEquipment.value){const selected=d.find(x=>String(x.id)===scanEquipment.value);if(selected){resetFilters();keyword.value=selected.code;tab.value='devices';notice.value='已通过设备标签定位：'+selected.name}else error.value='二维码对应的设备不存在';scanEquipment.value=null}
}
async function act(fn,msg=''){if(busy.value)return;busy.value=true;error.value='';notice.value='';try{await fn();if(msg)notice.value=msg}catch(e){error.value=e.message}finally{busy.value=false}}
async function login(){await act(async()=>{await request('/auth/login',{method:'POST',body:new URLSearchParams({username:username.value,password:password.value})});password.value='';user.value=await request('/auth/me');await refresh();await nextTick();window.scrollTo({top:0,behavior:'instant'})})}
function accountChanged(newUsername){menuOpen.value=false;user.value=null;username.value=newUsername;password.value='';confirmPassword.value='';registering.value=false;form.value=null;devices.value=[];bookings.value=[];teachers.value=[];reminders.value=[];tab.value='devices';error.value='';notice.value='账号信息已更新，请使用新的账号和密码重新登录';nextTick(()=>window.scrollTo({top:0,behavior:'instant'}))}
async function logout(){await act(async()=>{await request('/auth/logout',{method:'POST'});menuOpen.value=false;user.value=null;form.value=null;devices.value=[];bookings.value=[];tab.value='devices'})}
let formTrigger
async function closeForm() {
  form.value = null
  await nextTick()
  if (formTrigger?.isConnected) formTrigger.focus()
  formTrigger = null
}
async function open(type,value){
  formTrigger = document.activeElement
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
async function change(b,action){if(action==='cancel'&&!window.confirm('确定取消这笔预约？取消后如需使用设备，须重新申请。'))return;await act(async()=>{await request(action==='cancel'?`/bookings/${b.id}/cancel`:`/admin/bookings/${b.id}/${action}`,{method:'POST'});await refresh()},'操作成功')}
const time=t=>t?t.replace('T',' ').slice(0,16):'—'
const spotlightMotion = window.matchMedia('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)')
function moveSpotlight(event) {
  if (!spotlightMotion.matches || event.pointerType === 'touch') return
  const visual = event.currentTarget
  const bounds = visual.getBoundingClientRect()
  visual.style.setProperty('--spot-x', (event.clientX - bounds.left) + 'px')
  visual.style.setProperty('--spot-y', (event.clientY - bounds.top) + 'px')
}
function cancellable(b){return b.username===user.value?.username&&(b.status==='PENDING'||(b.status==='APPROVED'&&new Date(b.startTime+'+08:00')>new Date()))}
onMounted(async()=>{try{user.value=await request('/auth/me');await refresh()}catch(e){if(e.status!==401)error.value='无法连接服务，请启动后端'}finally{initializing.value=false}reminderTimer=setInterval(async()=>{if(user.value && admitted.value){try{reminders.value=await request('/reminders')}catch{}}},60000)})
onUnmounted(()=>clearInterval(reminderTimer))
</script>
<template>
<a class="skip-link" href="#main-content">跳到主要内容</a>
<div class="layout" :class="{'auth-layout':!admitted}">
<aside v-if="admitted" class="sidebar" @keydown.esc="closeMenu">
 <div class="brand"><div class="brand-symbol"><UiIcon name="signal" :size="25"/></div><div><strong>研序 <span>LabSpace</span></strong><small>实验室设备管理平台</small></div></div>
 <button ref="menuToggle" type="button" class="menu-toggle" :aria-expanded="menuOpen" aria-controls="workspace-nav" @click="menuOpen=!menuOpen"><UiIcon :name="menuOpen?'close':'menu'" :size="18"/>菜单</button>
 <nav id="workspace-nav" aria-label="主导航" :class="{'is-open':menuOpen}"><button v-for="item in navItems" :key="item.id" class="nav-item" :data-page="item.id" :class="{active:tab===item.id}" :aria-current="tab===item.id?'page':undefined" @click="navigate(item.id)"><UiIcon :name="item.icon"/><span>{{item.label}}</span><span v-if="item.id==='bookings'&&bookings.filter(b=>b.status==='PENDING').length" class="nav-count" aria-hidden="true">{{bookings.filter(b=>b.status==='PENDING').length}}</span><UiIcon v-else-if="tab===item.id" name="chevron" :size="14"/></button></nav>
 <div class="sidebar-profile"><span class="avatar">{{user.username.slice(0,1).toUpperCase()}}</span><div><strong>{{user.username}}</strong><small>{{roleLabel}}</small></div><span class="profile-dot" title="已登录"></span></div>
</aside>
<main ref="mainContent" id="main-content" tabindex="-1"><header v-if="user" class="topbar"><div class="breadcrumb">工作空间 <UiIcon name="chevron" :size="13"/><strong>{{admitted ? currentNav.label : '成员资格'}}</strong></div><div class="header-right"><span class="date-label">{{dateLabel}}</span><span class="role-label"><UiIcon name="shield" :size="14"/>{{admin?'管理端':teacher?'教师端':'学生端'}}</span><button class="logout-button" :disabled="busy" @click="logout"><UiIcon name="logout" :size="16"/><span>{{user.username}} · 退出</span></button></div></header><div class="page-content" :class="{'auth-content':!user}"><p v-if="error" class="error" role="alert">{{error}}</p><p v-if="notice" class="success" role="status">{{notice}}</p>
<section v-if="initializing" class="initial-loading" role="status" aria-label="正在加载工作空间"><div class="skeleton-line"></div><div class="skeleton-line"></div><div class="loading-tiles"><span></span><span></span><span></span></div><p>正在加载工作空间…</p></section>
<section v-else-if="!user" class="auth-scene"><AuthArtwork/><div class="auth-form-area"><div class="login-card"><h1>{{registering?'注册学生账号':'登录实验室平台'}}</h1><p v-if="registering" class="muted">注册后请联系实验室管理员核实身份，核准后即可预约。</p><form @submit.prevent="registering?register():login()"><label for="username">账号</label><input id="username" v-model="username" autocomplete="username" required :maxlength="registering?32:50" :minlength="registering?4:undefined" :pattern="registering?'[A-Za-z][A-Za-z0-9_]{3,31}':undefined"><small v-if="registering" class="muted">4—32位字母、数字或下划线，以字母开头；账号统一保存为小写。</small><label for="password">密码</label><input id="password" v-model="password" type="password" :autocomplete="registering?'new-password':'current-password'" required :minlength="registering?8:undefined" :maxlength="registering?64:undefined"><small v-if="registering" class="muted">8—64个字符；建议使用字母、数字和符号组合。</small><template v-if="registering"><label for="confirm-password">确认密码</label><input id="confirm-password" v-model="confirmPassword" type="password" autocomplete="new-password" required minlength="8" maxlength="64"></template><button :disabled="busy">{{busy?'处理中…':registering?'注册账号':'登录'}}</button><button type="button" class="secondary" :disabled="busy" @click="switchAuth">{{registering?'已有账号，返回登录':'没有账号？立即注册'}}</button></form><RecoverAccount v-if="!registering"/></div></div></section>
<section v-else-if="!admitted" class="panel"><h1>{{user.membership.state==='REJECTED'?'成员申请已驳回':'等待成员核准'}}</h1><p>请向实验室管理员提供你的登录账号 <strong>{{user.username}}</strong> 以核实身份。</p><p v-if="user.membership.note">审核说明：{{user.membership.note}}</p><button :disabled="busy" @click="act(refresh)">刷新审核进度</button></section>
<template v-else>
<div v-if="reminders.length" class="reminder-banner"><span>有 {{reminders.length}} 条超时待办，请及时处理。</span><button class="secondary" @click="navigate('compliance')">查看超时记录</button></div>
<section class="workspace-hero" :class="'hero-'+tab">
 <div class="hero-copy"><h1>{{pageTitle}}</h1><p v-if="tabDescription">{{tabDescription}}</p>
  <div v-if="tab==='devices'" class="catalog-action">
   <button v-if="admin" @click="open('equipment',{code:'',name:'',category:'',location:'',status:'AVAILABLE'})"><UiIcon name="plus" :size="16"/>新增设备</button>
   <button v-else @click="documentSearch"><UiIcon name="search" :size="16"/>查找设备</button>
  </div>
 </div>
 <img v-if="tab==='devices'" class="hero-instrument" src="/scope-studio.webp" alt="" fetchpriority="high">
 <span v-if="tab==='devices'" class="hero-caption">数字示波器</span>
</section>
<dl v-if="tab==='devices'" class="catalog-totals">
 <div v-for="metric in catalogTotals" :key="metric.icon">
  <dt><UiIcon :name="metric.icon" :size="15"/>{{metric.label}}</dt>
  <dd>{{metric.value}}<small>{{metric.unit}}</small></dd>
 </div>
</dl>
<form v-if="form" class="panel" @submit.prevent="submit"><h2>{{kind==='booking'?'提交预约':kind==='equipment'?'维护设备':form.approve?'通过预约':'驳回预约'}}</h2>
<template v-if="kind==='booking'"><p>{{form.equipmentName}}</p><div class="slot-query"><label>查询日期<input v-model="slotDate" type="date" required></label><button type="button" class="secondary" :disabled="busy||!slotDate" @click="lookupSlots">查看已占时段</button></div><div v-if="slots" class="slot-results"><p class="muted">{{slots.date}} · 仅显示已确认预约，不包含待审批申请</p><p v-for="(slot,i) in slots.slots" :key="i">{{time(slot.startTime)}} 至 {{time(slot.endTime)}} · {{labels[slot.status]}}</p><p v-if="!slots.slots.length" class="muted">当日暂无已确认占用，请以提交和审批时的冲突校验为准。</p></div><label v-if="!admin&&!teacher">审核教师<select v-model="form.teacherId" aria-label="审核教师" required><option value="" disabled>请选择审核教师</option><option v-for="t in teachers" :key="t.id" :value="t.id">{{t.username}}</option></select></label><p v-if="!admin&&!teacher&&!teachers.length" class="error">暂无可选教师，请联系管理员设置教师账号。</p><label>开始时间<input v-model="form.startTime" type="datetime-local" required></label><label>结束时间<input v-model="form.endTime" type="datetime-local" required></label><label>实验用途<textarea v-model="form.purpose" required maxlength="500" rows="3"></textarea></label></template>
<template v-else-if="kind==='equipment'"><label>设备编号<input v-model="form.code" maxlength="50" required></label><label>设备名称<input v-model="form.name" maxlength="100" required></label><label>分类<input v-model="form.category" maxlength="100" required></label><label>位置<input v-model="form.location" maxlength="100" required></label><label>状态<select v-model="form.status" required><option value="AVAILABLE">可预约</option><option value="MAINTENANCE">维护中</option><option value="DISABLED">停用</option></select></label></template>
<label v-else>审批意见<textarea v-model="form.note" :required="!form.approve" maxlength="500" rows="3"></textarea></label><div class="actions"><button :disabled="busy">{{kind==='booking'?'提交预约':kind==='equipment'?'保存设备':form.approve?'确认通过':'确认驳回'}}</button><button type="button" class="secondary" @click="closeForm">关闭</button></div></form>
<section v-if="tab==='devices'" class="equipment-section"><div class="filter-panel"><div class="toolbar"><div class="search-field"><UiIcon name="search" :size="18"/><label for="search" class="sr-only">检索设备</label><input type="search" id="search" v-model="keyword" placeholder="搜索设备名称、编号或实验室…"></div><label class="status-filter"><UiIcon name="filter" :size="17"/><select v-model="availability" aria-label="设备状态筛选"><option value="ALL">全部状态</option><option value="AVAILABLE">可预约</option><option value="MAINTENANCE">维护中</option><option value="DISABLED">停用</option></select></label></div><div class="category-tabs" aria-label="设备分类"><button v-for="c in categories" :key="c" :class="{selected:category===c}" :aria-pressed="category===c" @click="category=c">{{c}}</button></div></div><div class="resource-results"><h2>设备列表 <span>{{filtered.length}} 台</span></h2><small class="plate-key">图片为分类示意</small><button v-if="keyword || category!=='全部分类' || availability!=='ALL'" class="quiet-button" @click="resetFilters">重置筛选</button></div><div class="cards"><article v-for="d in filtered" :key="d.id" class="equipment-card"><div class="equipment-visual" @pointermove="moveSpotlight" :class="'visual-'+plateVariant(d.category)"><span class="equipment-category">{{d.category}}</span><span :class="['badge',d.status]">{{labels[d.status]}}</span><img v-if="categoryPlates[plateVariant(d.category)]" class="equipment-art category-photo" :src="categoryPlates[plateVariant(d.category)]" alt="" loading="lazy" decoding="async"><EquipmentArt v-else :variant="3"/></div><div class="equipment-body"><h2>{{d.name}}</h2><span class="code">{{d.code}}</span><p class="location"><UiIcon name="pin" :size="15"/>{{d.location}}</p><div class="equipment-footer"><button :disabled="busy||d.status!=='AVAILABLE'" @click="open('booking',{equipmentId:d.id,equipmentName:d.name,startTime:'',endTime:'',purpose:''})">申请预约<UiIcon name="arrow" :size="16"/></button><button v-if="admin" class="secondary" @click="open('equipment',d)">编辑</button></div></div></article></div><div v-if="!filtered.length" class="empty"><UiIcon name="search" :size="32"/><h2>没有找到匹配的设备</h2><p>试试其他关键词，或调整分类与状态筛选。</p><button class="secondary" @click="resetFilters">清除筛选</button></div></section>
<OperationsPanel v-if="tab==='overview'||tab==='maintenance'" :key="tab" :mode="tab" :admin="admin" :devices="devices" @updated="act(refresh)"/><AccountSettings v-else-if="tab==='account'" :user="user" @changed="accountChanged"/><AssetPanel v-else-if="tab==='ledger'" :admin="admin" :devices="devices" @reserve="asset=>open('booking',{equipmentId:asset.id,equipmentName:asset.name,startTime:'',endTime:'',purpose:''})" @updated="act(refresh)"/><MemberAdmin v-else-if="tab==='users'" :username="user.username"/><ProjectModules v-else-if="['teaching','compliance','reports'].includes(tab)" :key="tab" :mode="tab" :admin="admin" :teacher="teacher" @updated="act(refresh)"/><section v-else-if="tab==='bookings'"><div class="section-heading"><div><h2>{{admin?'预约记录':'我的预约'}} <span>{{bookings.length}}</span></h2><p>预约时间均为北京时间，审批通过后，可在预约时段签到，使用结束后登记归还。</p></div><button class="secondary" :disabled="busy" @click="act(refresh)"><UiIcon name="refresh" :size="16"/>刷新记录</button></div><div class="records"><article v-for="b in bookings" :key="b.id"><div class="card-top"><span class="code">预约 #{{b.id}} · {{b.username}}</span><span :class="['badge',b.status]">{{labels[b.status]}}</span></div><h2>{{b.equipmentName}}</h2><p class="booking-time"><UiIcon name="calendar" :size="16"/>{{time(b.startTime)}} <span>至</span> {{time(b.endTime)}}</p><p class="muted">用途：{{b.purpose}}</p><BookingTimeline :booking="b"/><div class="actions"><template v-if="admin&&b.status==='PENDING'"><button :disabled="busy||(b.teacherDecision&&b.teacherDecision!=='APPROVED')" @click="open('review',{id:b.id,approve:true,note:''})">通过</button><button class="secondary" :disabled="busy" @click="open('review',{id:b.id,approve:false,note:''})">驳回</button></template><button v-if="admin&&b.status==='APPROVED'" :disabled="busy" @click="change(b,'use')">登记领用</button><button v-if="admin&&b.status==='IN_USE'" :disabled="busy" @click="change(b,'return')">确认归还</button><button v-if="!admin&&b.username===user.username&&b.status==='APPROVED'" :disabled="busy" @click="checkIn(b)">签到使用</button><button v-if="!admin&&b.username===user.username&&b.status==='IN_USE'" :disabled="busy" @click="returnMine(b)">归还设备</button><button v-if="cancellable(b)" class="secondary" :disabled="busy" @click="change(b,'cancel')">取消预约</button></div></article></div><div v-if="!bookings.length" class="empty"><UiIcon name="calendar" :size="28"/><h2>暂无预约记录</h2><button class="secondary" @click="navigate('devices')">浏览设备</button></div></section>
</template></div>
<footer v-if="user" class="page-footer">
  <div class="footer-identity"><UiIcon name="signal" :size="22"/><strong>研序 <span>LabSpace</span></strong></div>
  <svg class="footer-trace" viewBox="0 0 240 32" fill="none" aria-hidden="true"><defs><linearGradient id="trace-fade"><stop stop-color="#427c73" stop-opacity="0"/><stop offset=".35" stop-color="#427c73"/><stop offset="1" stop-color="#427c73" stop-opacity="0"/></linearGradient></defs><path d="M0 17h44c9 0 10-7 16-7s8 14 15 14 9-22 17-22 10 27 19 27 10-18 19-18 10 10 18 10 8-4 15-4h77" stroke="url(#trace-fade)" stroke-width="1.5"/></svg>
  <div class="footer-controls"><span class="footer-zone">北京时间 UTC+8</span><button type="button" class="quiet-button" @click="backToTop">返回顶部<UiIcon name="up" :size="16"/></button></div>
</footer></main></div>
</template>
