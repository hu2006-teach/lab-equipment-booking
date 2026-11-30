// Run after start-demo.ps1. Uses local demo credentials without printing them.
import { chromium } from '../.tools/browser-check/node_modules/playwright/index.mjs'
import { readFile,writeFile,mkdir } from 'node:fs/promises'
import assert from 'node:assert/strict'
import { fileURLToPath } from 'node:url'
const base='http://127.0.0.1:5173'
const secrets=JSON.parse(await readFile(new URL('../.local/development-secrets.json',import.meta.url),'utf8'))
const browser=await chromium.launch({channel:'msedge',headless:true})
const checks=[]
const stamp=Date.now()
async function check(name,fn){await fn();checks.push(name);console.log('PASS '+name)}
async function login(context,username){
  const page=await context.newPage();await page.goto(base)
  await page.locator('#username').fill(username);await page.locator('#password').fill(secrets.demoPassword)
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor();return page
}
async function write(context,path,data,method='POST'){
  const csrf=await (await context.request.get(base+'/api/auth/csrf')).json()
  return context.request.fetch(base+'/api'+path,{method,headers:{[csrf.headerName]:csrf.token},data})
}
const localTime=date=>new Date(date.getTime()+8*3600000).toISOString().slice(0,19)
try{
  const student=await browser.newContext(),admin=await browser.newContext(),teacher=await browser.newContext()
  const studentPage=await login(student,'student'),adminPage=await login(admin,'admin')
  await login(teacher,'teacher')
  const reviewers=await(await student.request.get(base+'/api/teachers')).json()
  const reviewer=reviewers.find(t=>t.username==='teacher');assert(reviewer,'演示教师 teacher 必须为可选审核教师')
  await check('学生、教师和管理员浏览器登录',async()=>{
    assert(await studentPage.getByRole('button',{name:'student · 退出'}).isVisible())
    const me=await(await teacher.request.get(base+'/api/auth/me')).json();assert(me.roles.includes('ROLE_TEACHER'))
  })
  const code='VERIFY-'+stamp
  await adminPage.getByRole('button',{name:'新增设备',exact:true}).click()
  for(const [label,value] of Object.entries({'设备编号':code,'设备名称':'联调验证设备 '+stamp,'分类':'测试资源','位置':'联调实验室'}))await adminPage.getByLabel(label,{exact:true}).fill(value)
  await adminPage.getByRole('button',{name:'确认提交'}).click()
  await adminPage.getByRole('status').filter({hasText:'操作成功'}).waitFor()
  const equipment=await (await student.request.get(base+'/api/equipment')).json()
  const device=equipment.find(e=>e.code===code);assert(device)
  await check('管理员新增设备持久化',async()=>assert.equal(device.status,'AVAILABLE'))
  await studentPage.reload();await studentPage.locator('#search').fill(code)
  await studentPage.getByRole('button',{name:'申请预约',exact:true}).click()
  await studentPage.getByLabel('审核教师',{exact:true}).selectOption(String(reviewer.id))
  const future=new Date(Date.now()+86400000)
  await studentPage.getByLabel('开始时间').fill(localTime(future).slice(0,16))
  await studentPage.getByLabel('结束时间').fill(localTime(new Date(future.getTime()+3600000)).slice(0,16))
  const browserPurpose='浏览器联调：未来时间预约 '+stamp
  await studentPage.getByLabel('实验用途').fill(browserPurpose)
  await studentPage.getByRole('button',{name:'确认提交'}).click()
  await studentPage.getByRole('status').filter({hasText:'操作成功'}).waitFor()
  await check('学生通过页面提交并查看预约',async()=>assert(await studentPage.getByText('用途：'+browserPurpose,{exact:true}).isVisible()))
  let records=await (await student.request.get(base+'/api/bookings')).json()
  const first=records.find(b=>b.equipmentId===device.id)
  assert.equal((await write(student,'/bookings',{equipmentId:device.id,startTime:first.startTime,endTime:first.endTime,purpose:'并发冲突验证',teacherId:reviewer.id})).status(),201)
  records=await (await student.request.get(base+'/api/bookings')).json()
  const second=records.find(b=>b.equipmentId===device.id&&b.id!==first.id)
  assert.equal((await write(admin,`/admin/bookings/${first.id}/review`,{approve:true,note:'尚未经教师审核'})).status(),409)
  for(const b of [first,second])assert.equal((await write(teacher,`/teacher/bookings/${b.id}/review`,{approve:true,note:'同意学生实验申请'})).status(),204)
  const results=await Promise.all([first,second].map(b=>write(admin,`/admin/bookings/${b.id}/review`,{approve:true,note:'并发验证'})))
  await check('真实MySQL并发审批仅一个成功',async()=>assert.deepEqual(results.map(r=>r.status()).sort(),[204,409]))
  const winner=[first,second][results.findIndex(r=>r.status()===204)],loser=[first,second][results.findIndex(r=>r.status()===409)]
  assert.equal((await write(student,`/bookings/${winner.id}/cancel`)).status(),204)
  assert.equal((await write(student,`/bookings/${loser.id}/cancel`)).status(),204)
  await check('普通用户不能访问审批接口',async()=>assert.equal((await write(student,`/admin/bookings/${first.id}/review`,{approve:true})).status(),403))
  const start=new Date(Date.now()+12000),end=new Date(start.getTime()+3600000)
  const livePurpose='完整领用归还验证 '+stamp
  assert.equal((await write(student,'/bookings',{equipmentId:device.id,startTime:localTime(start),endTime:localTime(end),purpose:livePurpose,teacherId:reviewer.id})).status(),201)
  records=await (await student.request.get(base+'/api/bookings')).json()
  const live=records.find(b=>b.equipmentId===device.id&&b.status==='PENDING')
  assert.equal((await write(teacher,`/teacher/bookings/${live.id}/review`,{approve:true,note:'同意领用归还验证'})).status(),204)
  assert.equal((await write(admin,`/admin/bookings/${live.id}/review`,{approve:true,note:'同意'})).status(),204)
  await new Promise(resolve=>setTimeout(resolve,Math.max(0,start.getTime()-Date.now()+1000)))
  assert.equal((await write(admin,`/admin/bookings/${live.id}/use`)).status(),204)
  assert.equal((await write(admin,`/admin/bookings/${live.id}/return`)).status(),204)
  records=await (await student.request.get(base+'/api/bookings')).json()
  const completed=records.find(b=>b.id===live.id)
  await check('真实MySQL领用归还及历史记录',async()=>{assert.equal(completed.status,'COMPLETED');assert(completed.usedAt&&completed.returnedAt)})
  await adminPage.getByRole('button',{name:'预约管理',exact:true}).click()
  await adminPage.getByRole('button',{name:'刷新记录'}).click()
  await adminPage.getByText('用途：'+livePurpose,{exact:true}).waitFor()
  await mkdir(new URL('../.local/screenshots/',import.meta.url),{recursive:true})
  await adminPage.screenshot({path:fileURLToPath(new URL('../.local/screenshots/admin-bookings.png',import.meta.url)),fullPage:true})
  await studentPage.getByRole('button',{name:'设备资源',exact:true}).click()
  await studentPage.setViewportSize({width:390,height:844})
  await check('手机宽度无横向溢出',async()=>assert(await studentPage.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth)))
  await writeFile(new URL('../.local/browser-verification.json',import.meta.url),JSON.stringify({at:new Date().toISOString(),checks,deviceCode:code},null,2))
  console.log('All '+checks.length+' browser/MySQL checks passed.')
}finally{await browser.close()}
