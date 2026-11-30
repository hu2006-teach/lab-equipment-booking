import {chromium} from '../.tools/browser-check/node_modules/playwright/index.mjs'
import {readFile,writeFile,mkdir} from 'node:fs/promises'
import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const base='http://127.0.0.1:5173',root=new URL('../',import.meta.url)
const secrets=JSON.parse(await readFile(new URL('.local/development-secrets.json',root),'utf8'))
const browser=await chromium.launch({channel:'msedge',headless:true}),checks=[],errors=[]
const output=new URL('.local/screenshots/course/',root);await mkdir(output,{recursive:true})
const stamp=Date.now(),purpose='课程全流程验证 '+stamp,code='COURSE-'+stamp
const local=d=>new Date(d.getTime()+28800000).toISOString().slice(0,19)
const execute=promisify(execFile)
const pass=x=>{checks.push(x);console.log('PASS '+x)}
async function login(name){const context=await browser.newContext({viewport:{width:1440,height:1000}}),page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));await page.goto(base);await page.locator('#username').fill(name);await page.locator('#password').fill(secrets.demoPassword);await page.getByRole('button',{name:'登录',exact:true}).click();await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor();return {context,page}}
async function write(context,url,data,method='POST'){const csrf=await(await context.request.get(base+'/api/auth/csrf')).json();return context.request.fetch(base+'/api'+url,{method,headers:{[csrf.headerName]:csrf.token},data})}
async function json(context,url){const response=await context.request.get(base+'/api'+url);assert.equal(response.status(),200,url);return response.json()}
try{
 const admin=await login('admin'),student=await login('student'),teacher=await login('teacher')
 assert((await json(teacher.context,'/auth/me')).roles.includes('ROLE_TEACHER'))
 assert.equal((await teacher.context.request.get(base+'/api/admin/users')).status(),403)
 assert.equal((await student.context.request.get(base+'/api/teacher/bookings')).status(),403)
 pass('学生、教师、管理员真实登录及接口权限隔离')
 assert.equal((await write(admin.context,'/admin/equipment',{code,name:'课程验证设备 '+stamp,category:'课程验证',location:'课程测试实验室',status:'AVAILABLE'})).status(),201)
 const device=(await json(admin.context,'/equipment')).find(d=>d.code===code)
 await admin.page.getByRole('button',{name:'设备台账',exact:true}).click()
 await admin.page.getByLabel('检索台账',{exact:true}).fill(code)
 await admin.page.getByRole('button',{name:'编辑台账',exact:true}).click()
 await admin.page.getByLabel('型号',{exact:true}).fill('MODEL-'+stamp)
 await admin.page.getByLabel('保管责任人',{exact:true}).fill('课程验证责任人')
 await admin.page.getByRole('button',{name:'保存台账',exact:true}).click()
 await admin.page.getByRole('status').filter({hasText:'设备台账已保存'}).waitFor()
 assert.equal((await json(admin.context,`/assets/${device.id}`)).model,'MODEL-'+stamp)
 pass('台账资料通过页面保存并持久化')
 await admin.page.getByRole('button',{name:'二维码标签',exact:true}).click()
 await admin.page.getByRole('button',{name:'下载 SVG 标签',exact:true}).waitFor()
 const label=base+'/?equipment='+device.id
 assert.equal(await admin.page.getByLabel('标签入口地址',{exact:true}).inputValue(),label)
 const downloadWait=admin.page.waitForEvent('download');await admin.page.getByRole('button',{name:'下载 SVG 标签',exact:true}).click();const download=await downloadWait;await download.saveAs(fileURLToPath(new URL('asset-label.svg',output)))
 const svg=await readFile(new URL('asset-label.svg',output),'utf8');assert(svg.includes('<svg')&&svg.includes('<path')&&svg.includes(code))
 const popupWait=admin.page.waitForEvent('popup');await admin.page.getByRole('button',{name:'打印标签',exact:true}).click();const popup=await popupWait;await popup.getByRole('button',{name:'打印此标签',exact:true}).waitFor();await popup.close()
 await student.page.goto(label);await student.page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor();assert.equal(await student.page.locator('#search').inputValue(),code)
 pass('真实二维码 SVG 下载、打印预览和扫码入口定位')
 await student.page.getByRole('button',{name:'申请预约',exact:true}).click()
 const tomorrow=new Date(Date.now()+86400000)
 await student.page.getByLabel('开始时间',{exact:true}).fill(local(tomorrow).slice(0,16));await student.page.getByLabel('结束时间',{exact:true}).fill(local(new Date(tomorrow.getTime()+3600000)).slice(0,16))
 await student.page.getByLabel('实验用途',{exact:true}).fill(purpose)
 const teachers=await json(student.context,'/teachers'),teacherId=teachers.find(t=>t.username==='teacher').id
 await student.page.getByLabel('审核教师',{exact:true}).selectOption(String(teacherId))
 await student.page.getByRole('button',{name:'确认提交',exact:true}).click();await student.page.getByRole('status').filter({hasText:'操作成功'}).waitFor()
 let bookings=await json(student.context,'/bookings'),booking=bookings.find(b=>b.purpose===purpose)
 assert.equal((await write(admin.context,`/admin/bookings/${booking.id}/review`,{approve:true,note:'绕过教师测试'})).status(),409)
 pass('学生页面按时段预约，管理员不能跳过教师审核')
 await teacher.page.getByRole('button',{name:'教师审核',exact:true}).click()
 const teacherCard=teacher.page.locator('article').filter({hasText:purpose})
 await teacherCard.getByRole('button',{name:'教师通过',exact:true}).click();await teacher.page.getByLabel('审核意见',{exact:true}).fill('同意开展课程实验')
 await teacher.page.getByRole('button',{name:'确认提交',exact:true}).click();await teacher.page.getByRole('status').filter({hasText:'操作已保存'}).waitFor()
 await admin.page.getByRole('button',{name:'预约管理',exact:true}).click();await admin.page.getByRole('button',{name:'刷新记录',exact:true}).click()
 const adminCard=admin.page.locator('article').filter({hasText:purpose});await adminCard.getByRole('button',{name:'通过',exact:true}).click();await admin.page.getByRole('button',{name:'确认提交',exact:true}).click();await adminCard.getByText('已通过',{exact:true}).waitFor()
 assert.equal((await json(student.context,'/bookings')).find(b=>b.id===booking.id).status,'APPROVED')
 assert.equal((await write(student.context,'/bookings',{equipmentId:device.id,startTime:booking.startTime,endTime:booking.endTime,purpose:'重叠拒绝 '+stamp,teacherId})).status(),409)
 const slots=await json(student.context,`/equipment/${device.id}/availability?date=${booking.startTime.slice(0,10)}`);assert.equal(slots.slots.length,1)
 assert.equal((await write(student.context,`/bookings/${booking.id}/cancel`)).status(),204)
 pass('教师与管理员页面两级审批，真实冲突检测与占用时段查询')
 const start=new Date(Date.now()+13000),end=new Date(start.getTime()+3600000),livePurpose='签到归还验证 '+stamp
 assert.equal((await write(student.context,'/bookings',{equipmentId:device.id,startTime:local(start),endTime:local(end),purpose:livePurpose,teacherId})).status(),201)
 booking=(await json(student.context,'/bookings')).find(b=>b.purpose===livePurpose)
 assert.equal((await write(teacher.context,`/teacher/bookings/${booking.id}/review`,{approve:true,note:''})).status(),204)
 assert.equal((await write(admin.context,`/admin/bookings/${booking.id}/review`,{approve:true,note:''})).status(),204)
 assert.equal((await write(teacher.context,`/bookings/${booking.id}/check-in`)).status(),403)
 await new Promise(resolve=>setTimeout(resolve,Math.max(0,start.getTime()-Date.now()+1000)))
 await student.page.getByRole('button',{name:'我的预约',exact:true}).click();await student.page.getByRole('button',{name:'刷新记录',exact:true}).click()
 const liveCard=student.page.locator('article').filter({hasText:livePurpose});await liveCard.getByRole('button',{name:'签到使用',exact:true}).click();await liveCard.getByText('使用中',{exact:true}).waitFor()
 assert.equal((await json(admin.context,`/assets/${device.id}`)).borrowingState,'IN_USE')
 await new Promise(resolve=>setTimeout(resolve,3500))
 // Reproducible overdue fixture: only this script's own booking row is moved, never user records.
 const runtime=path.join(process.env.LOCALAPPDATA,'LabBookingRuntime'),mysql=path.join(runtime,'mysql-8.4.13-winx64/bin/mysql.exe')
 const late=local(new Date(Date.now()-1000))
 await execute(mysql,[`--defaults-extra-file=${path.join(runtime,'mysql-client.ini')}`,'--database=lab_booking','--batch','--skip-column-names','-e',`UPDATE booking SET end_time='${late}' WHERE id=${booking.id} AND equipment_id=${device.id} AND purpose='${livePurpose}' AND status='IN_USE';`])
 const reminders=await json(student.context,'/reminders');assert(reminders.some(r=>r.bookingId===booking.id&&r.kind==='OVERDUE_RETURN'))
 await liveCard.getByRole('button',{name:'归还设备',exact:true}).click();await liveCard.getByText('已完成',{exact:true}).waitFor()
 const violations=await json(student.context,'/violations');assert(violations.some(v=>v.bookingId===booking.id&&v.status==='RESOLVED'))
 assert(!(await json(student.context,'/reminders')).some(r=>r.bookingId===booking.id))
 assert.equal((await json(admin.context,`/assets/${device.id}`)).borrowingState,'IDLE')
 pass('本人签到、借用状态、真实 MySQL 超时提醒、归还和违约历史保留')
 await student.page.getByRole('button',{name:'提醒与违约',exact:true}).click();await student.page.getByText('超时未归还 · 超时',{exact:false}).waitFor()
 await admin.page.getByRole('button',{name:'统计报表',exact:true}).click();await admin.page.getByRole('button',{name:'导出 CSV',exact:true}).waitFor()
 const report=await json(admin.context,'/reports');assert.equal(report.scope,'ALL');assert(report.equipment.find(e=>e.equipmentId===device.id).actualUsageHours>0)
 assert.equal((await json(student.context,'/reports')).scope,'SELF');assert.equal((await json(teacher.context,'/reports')).scope,'ALL')
 const csvDownload=admin.page.waitForEvent('download');await admin.page.getByRole('button',{name:'导出 CSV',exact:true}).click();await(await csvDownload).saveAs(fileURLToPath(new URL('usage-report.csv',output)))
 assert((await readFile(new URL('usage-report.csv',output),'utf8')).includes(code))
 pass('真实使用率、三角色统计范围和页面 CSV 导出')
 await admin.page.screenshot({path:fileURLToPath(new URL('reports-desktop.png',output)),fullPage:true})
 for(const name of ['设备台账','提醒与违约','统计报表','角色管理']){
  await admin.page.getByRole('button',{name,exact:true}).click();await admin.page.setViewportSize({width:390,height:844});assert(await admin.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),name+' overflow');await admin.page.setViewportSize({width:1440,height:1000})
 }
 pass('台账、违约、报表、角色管理在手机宽度无整页横向溢出')
 assert.deepEqual(errors,[])
 await writeFile(new URL('.local/course-verification.json',root),JSON.stringify({at:new Date().toISOString(),checks,deviceCode:code,bookingId:booking.id},null,2))
}finally{await browser.close()}
