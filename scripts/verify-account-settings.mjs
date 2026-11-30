// Real-browser credential QA. Only disposable accounts are renamed or given new passwords.
// The existing administrator is used solely to grant/revoke roles on these test accounts.
import {chromium} from '../.tools/browser-check/node_modules/playwright/index.mjs'
import {randomBytes} from 'node:crypto'
import {readFile,writeFile,mkdir} from 'node:fs/promises'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

const base='http://127.0.0.1:5173',root=new URL('../',import.meta.url)
const configuration=JSON.parse(await readFile(new URL('.local/development-secrets.json',root),'utf8'))
const stamp=Date.now(),checks=[],pageErrors=[],knownPasswords=[]
const password=()=>{const value='Aa9!'+randomBytes(20).toString('hex');knownPasswords.push(value);return value}
const administratorName=process.env.LAB_TEST_ADMIN_USERNAME||'admin'
const administratorPassword=process.env.LAB_TEST_ADMIN_PASSWORD||configuration.demoPassword
knownPasswords.push(administratorPassword)
const fixtures={
 admin:{oldName:'acctadm_'+stamp,newName:'acctadm2_'+stamp,password:password(),nextPassword:password()},
 teacher:{oldName:'acctteach_'+stamp,newName:'acctteach2_'+stamp,password:password(),nextPassword:password()},
 student:{oldName:'acctstud_'+stamp,password:password()}
}
const wrongPassword=password()
const browser=await chromium.launch({channel:'msedge',headless:true})
let administrator,student,bookingId,ticketId,failure
const grantedIds=[]
const pass=name=>{checks.push(name);console.log('PASS '+name)}
const sanitize=value=>knownPasswords.reduce((text,secret)=>secret?text.split(secret).join('[redacted]'):text,String(value||''))
const local=date=>new Date(date.getTime()+28800000).toISOString().slice(0,19)

async function write(context,url,data,method='POST',form=false){
 const tokenResponse=await context.request.get(base+'/api/auth/csrf')
 assert(tokenResponse.status()===200,'无法获取测试会话凭证')
 const token=await tokenResponse.json()
 return context.request.fetch(base+'/api'+url,{method,headers:{[token.headerName]:token.token},...(form?{form:data}:{data})})
}
async function json(context,url){
 const response=await context.request.get(base+'/api'+url)
 assert(response.status()===200,`读取 ${url} 失败（HTTP ${response.status()}）`)
 return response.json()
}
async function signIn(context,username,secret,expected=204){
 const response=await write(context,'/auth/login',{username,password:secret},'POST',true)
 assert(response.status()===expected,`登录校验结果不符（预期 ${expected}，实际 ${response.status()}）`)
}
async function actor(username,secret,withPage=false){
 const context=await browser.newContext({viewport:{width:1440,height:1000}})
 await signIn(context,username,secret)
 if(!withPage)return {context}
 const page=await context.newPage();page.on('pageerror',error=>pageErrors.push(sanitize(error.message)))
 await page.goto(base);await page.getByRole('heading',{name:'发现可用的实验设备',exact:true}).waitFor()
 return {context,page}
}
async function settings(who){
 await who.page.getByRole('button',{name:'账号设置',exact:true}).click()
 await who.page.getByRole('heading',{name:'修改登录账号与密码',exact:true}).waitFor()
 await who.page.locator('#account-username').waitFor()
}
async function submitSettings(who,{username,currentPassword,newPassword='',confirmPassword=newPassword}){
 await who.page.locator('#account-username').fill(username)
 await who.page.locator('#account-current-password').fill(currentPassword)
 await who.page.locator('#account-new-password').fill(newPassword)
 await who.page.locator('#account-confirm-password').fill(confirmPassword)
 await who.page.getByRole('button',{name:'保存账号设置',exact:true}).click()
}
async function backAtSignIn(who,username){
 await who.page.getByRole('heading',{name:'登录实验室平台',exact:true}).waitFor()
 assert(await who.page.locator('#username').inputValue()===username,'保存后登录页未预填修改后的账号')
 assert(await who.page.locator('#password').inputValue()==='','保存后登录页残留密码')
}
async function signInPage(who,username,secret){
 await who.page.locator('#username').fill(username);await who.page.locator('#password').fill(secret)
 await who.page.getByRole('button',{name:'登录',exact:true}).click()
 await who.page.getByRole('heading',{name:'发现可用的实验设备',exact:true}).waitFor()
}
async function failSignIn(username,secret){
 const isolated=await browser.newContext()
 try{await signIn(isolated,username,secret,401)}finally{await isolated.close()}
}
function assertPublicAccount(account,secretValues){
 const keys=Object.keys(account).sort()
 assert(keys.join(',')==='id,role,username','账号读取接口包含非公开字段')
 const text=JSON.stringify(account)
 assert(secretValues.every(secret=>!text.includes(secret)),'账号读取接口泄漏凭据')
}

try{
 administrator=await actor(administratorName,administratorPassword)
 // Create fresh names and random secrets; no built-in user's credentials are changed.
 const registrar=await browser.newContext()
 for(const fixture of Object.values(fixtures)){
  const response=await write(registrar,'/auth/register',{username:fixture.oldName,password:fixture.password,confirmPassword:fixture.password})
  assert(response.status()===201,'无法创建本轮专用测试账号')
 }
 await registrar.close()
 const users=await json(administrator.context,'/admin/users')
 for(const [kind,role] of [['admin','ADMIN'],['teacher','TEACHER']]){
  const fixture=fixtures[kind],record=users.find(user=>user.username===fixture.oldName)
  assert(record,'新建测试账号未出现在管理员列表')
  fixture.id=record.id
  const response=await write(administrator.context,`/admin/users/${record.id}/role`,{role},'PUT')
  assert(response.status()===204,'无法为专用测试账号授权')
  grantedIds.push(record.id)
 }
 const admin=await actor(fixtures.admin.oldName,fixtures.admin.password,true)
 const teacher=await actor(fixtures.teacher.oldName,fixtures.teacher.password,true)
 const adminOther=await actor(fixtures.admin.oldName,fixtures.admin.password)
 const teacherOther=await actor(fixtures.teacher.oldName,fixtures.teacher.password)
 student=await actor(fixtures.student.oldName,fixtures.student.password)
 assert((await json(admin.context,'/auth/me')).roles.includes('ROLE_ADMIN'),'测试管理员角色不正确')
 assert((await json(teacher.context,'/auth/me')).roles.includes('ROLE_TEACHER'),'测试教师角色不正确')
 pass('一次性测试管理员和教师可登录，演示账号凭据保持不变')

 await settings(admin)
 const account=await json(admin.context,'/account')
 assertPublicAccount(account,Object.values(fixtures).flatMap(f=>[f.password,f.nextPassword].filter(Boolean)))
 assert(account.id===fixtures.admin.id&&account.role==='ADMIN','账号资料没有绑定到当前管理员')
 assert(await admin.page.locator('#account-current-password').inputValue()==='','当前密码被回显')
 assert(await admin.page.locator('#account-new-password').inputValue()==='','新密码被回显')
 assert(await admin.page.locator('#account-confirm-password').inputValue()==='','确认密码被回显')
 await mkdir(new URL('.local/screenshots/',root),{recursive:true})
 await admin.page.evaluate(()=>window.scrollTo(0,0))
 await admin.page.screenshot({path:fileURLToPath(new URL('.local/screenshots/account-settings.png',root)),fullPage:true})
 await admin.page.setViewportSize({width:390,height:844})
 assert(await admin.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'账号设置在手机宽度横向溢出')
 await admin.page.setViewportSize({width:1440,height:1000})
 pass('账号设置有空白密码字段、无凭据接口回显，手机宽度可用')

 await admin.page.locator('#account-username').fill(fixtures.admin.newName)
 await admin.page.getByRole('button',{name:'保存账号设置',exact:true}).click()
 await admin.page.getByRole('alert').filter({hasText:'请输入当前密码'}).waitFor()
 assert(await admin.page.locator('#account-current-password').getAttribute('aria-invalid')==='true','缺少当前密码未关联字段错误')
 await submitSettings(admin,{username:fixtures.admin.newName,currentPassword:wrongPassword,newPassword:fixtures.admin.nextPassword})
 await admin.page.getByRole('alert').filter({hasText:'当前密码'}).waitFor()
 assert(await admin.page.locator('#account-current-password').inputValue()==='','校验失败后未清除当前密码')
 assert((await json(admin.context,'/account')).username===fixtures.admin.oldName,'错误当前密码改变了账号')
 const duplicate=await write(admin.context,'/account',{username:administratorName,currentPassword:fixtures.admin.password},'PUT')
 assert(duplicate.status()===409,'重复账号没有被后端拒绝')
 const invalid=await write(admin.context,'/account',{username:fixtures.admin.oldName,currentPassword:fixtures.admin.password,newPassword:'short',confirmPassword:'short'},'PUT')
 assert(invalid.status()===400,'无效新密码没有被后端拒绝')
 pass('当前密码必填、错误密码、重名和密码规则均拒绝且不改变账号')

 await submitSettings(admin,{username:fixtures.admin.newName,currentPassword:fixtures.admin.password,newPassword:fixtures.admin.nextPassword})
 await backAtSignIn(admin,fixtures.admin.newName)
 assert((await admin.context.request.get(base+'/api/auth/me')).status()===401,'修改后当前会话仍有效')
 assert((await adminOther.context.request.get(base+'/api/auth/me')).status()===401,'修改后其他登录会话仍有效')
 assert((await adminOther.context.request.get(base+'/api/admin/users')).status()===401,'其他窗口仍有管理员权限')
 await failSignIn(fixtures.admin.oldName,fixtures.admin.password)
 await failSignIn(fixtures.admin.newName,fixtures.admin.password)
 await signInPage(admin,fixtures.admin.newName,fixtures.admin.nextPassword)
 const changedAdmin=await json(admin.context,'/account')
 assert(changedAdmin.id===fixtures.admin.id&&changedAdmin.role==='ADMIN','管理员身份或角色在修改后丢失')
 assert((await admin.context.request.get(base+'/api/admin/users')).status()===200,'修改后的管理员无法使用原权限')
 pass('管理员页面同时改账号与密码，新凭据可登录且所有旧会话撤销')

 const deviceCode='ACCOUNT-'+stamp,deviceName='账号设置验证设备 '+stamp
 assert((await write(administrator.context,'/admin/equipment',{code:deviceCode,name:deviceName,category:'账号验证',location:'账号测试实验室',status:'AVAILABLE'})).status()===201,'无法创建专用设备')
 const device=(await json(administrator.context,'/equipment')).find(item=>item.code===deviceCode)
 assert(device,'专用设备没有持久化')
 const start=new Date(Date.now()+86400000),purpose='账号更名审核归属 '+stamp
 assert((await write(student.context,'/bookings',{equipmentId:device.id,startTime:local(start),endTime:local(new Date(start.getTime()+3600000)),purpose,teacherId:fixtures.teacher.id})).status()===201,'无法创建教师归属测试预约')
 const assigned=(await json(student.context,'/bookings')).find(row=>row.purpose===purpose)
 assert(assigned,'专用预约没有持久化');bookingId=assigned.id
 const description='账号更名报修归属 '+stamp
 assert((await write(teacher.context,'/maintenance',{equipmentId:device.id,description})).status()===201,'无法创建教师报修历史')
 ticketId=(await json(administrator.context,'/maintenance')).find(row=>row.description===description)?.id
 assert(ticketId,'专用报修记录没有持久化')
 await settings(teacher)
 await submitSettings(teacher,{username:fixtures.teacher.newName,currentPassword:fixtures.teacher.password})
 await backAtSignIn(teacher,fixtures.teacher.newName)
 assert((await teacherOther.context.request.get(base+'/api/auth/me')).status()===401,'教师更名后旧窗口仍有效')
 await failSignIn(fixtures.teacher.oldName,fixtures.teacher.password)
 await signInPage(teacher,fixtures.teacher.newName,fixtures.teacher.password)
 const changedTeacher=await json(teacher.context,'/account')
 assert(changedTeacher.id===fixtures.teacher.id&&changedTeacher.role==='TEACHER','教师身份或角色在更名后丢失')
 const teachers=await json(teacher.context,'/teachers')
 assert(teachers.some(row=>row.id===fixtures.teacher.id&&row.username===fixtures.teacher.newName),'更名改变教师主键或名单归属')
 assert((await json(teacher.context,'/teacher/bookings')).some(row=>row.id===bookingId&&row.teacherName===fixtures.teacher.newName),'教师更名后失去原分配队列')
 assert((await json(teacher.context,'/maintenance')).some(row=>row.id===ticketId&&row.description===description),'教师更名后失去原报修记录')
 assert((await teacher.context.request.get(base+'/api/admin/users')).status()===403,'教师更名意外获得管理员权限')
 pass('教师可只改账号，教师主键、分配队列、报修历史和权限保留')

 const teacherBeforePassword=await actor(fixtures.teacher.newName,fixtures.teacher.password)
 await settings(teacher)
 await submitSettings(teacher,{username:fixtures.teacher.newName,currentPassword:fixtures.teacher.password,newPassword:fixtures.teacher.nextPassword})
 await backAtSignIn(teacher,fixtures.teacher.newName)
 assert((await teacherBeforePassword.context.request.get(base+'/api/auth/me')).status()===401,'仅改密码未撤销其他会话')
 await failSignIn(fixtures.teacher.newName,fixtures.teacher.password)
 await signInPage(teacher,fixtures.teacher.newName,fixtures.teacher.nextPassword)
 const finalTeacher=await json(teacher.context,'/account')
 assert(finalTeacher.id===fixtures.teacher.id&&finalTeacher.role==='TEACHER','仅改密码后教师身份改变')
 assertPublicAccount(finalTeacher,[fixtures.teacher.password,fixtures.teacher.nextPassword])
 pass('教师可只改密码，旧密码失效，新密码登录后仍为教师')

 const reclaimer=await browser.newContext()
 try{
  for(const fixture of [fixtures.admin,fixtures.teacher]){
   const response=await write(reclaimer,'/auth/register',{username:fixture.oldName,password:fixtures.student.password,confirmPassword:fixtures.student.password})
   assert(response.status()===409,'历史用户名被其他账号重新占用')
  }
 }finally{await reclaimer.close()}
 pass('旧账号名保留归属，不能被他人重新注册冒用历史身份')

 for(const who of [admin,teacher]){
  const body=await who.page.locator('body').innerText()
  assert(knownPasswords.every(secret=>!body.includes(secret)),'页面正文包含凭据')
  const storage=await who.page.evaluate(()=>JSON.stringify({local:{...localStorage},session:{...sessionStorage}}))
  assert(knownPasswords.every(secret=>!storage.includes(secret)),'浏览器持久存储包含凭据')
 }
 assert(pageErrors.length===0,'账号设置过程中出现未捕获脚本错误')
 pass('页面正文、读取接口和浏览器存储不泄漏密码，无脚本异常')
}catch(error){
 failure=sanitize(error.message)
 console.error('FAIL '+failure)
 process.exitCode=1
}finally{
 // These ids and the booking belong exclusively to this invocation.
 // Do not leave randomly-passworded test administrator accounts privileged.
 if(administrator){
  try{
   if(student&&bookingId)await write(student.context,`/bookings/${bookingId}/cancel`)
   if(ticketId)await write(administrator.context,`/admin/maintenance/${ticketId}/dismiss`,{note:'账号设置自动验证完成',restore:false})
   for(const id of grantedIds){
    const response=await write(administrator.context,`/admin/users/${id}/role`,{role:'STUDENT'},'PUT')
    assert(response.status()===204,'临时测试账号的特权未能撤销')
   }
  }catch{
   console.error('Temporary fixture cleanup could not finish; no existing user credentials were changed.')
   failure ||= '临时测试角色清理未完成，请检查本次测试账号。'
   process.exitCode=1
  }
 }
 try{
  await writeFile(new URL('.local/account-verification.json',root),JSON.stringify({at:new Date().toISOString(),checks,passed:!failure,...(failure?{failure}:{}),fixtures:{adminId:fixtures.admin.id,teacherId:fixtures.teacher.id,bookingId}},null,2))
 }finally{await browser.close()}
}
