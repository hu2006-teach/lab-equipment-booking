import {chromium} from '../.tools/browser-check/node_modules/playwright/index.mjs'
import {readFile,writeFile,mkdir} from 'node:fs/promises'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'
const base='http://127.0.0.1:5173',secrets=JSON.parse(await readFile(new URL('../.local/development-secrets.json',import.meta.url),'utf8'))
const browser=await chromium.launch({channel:'msedge',headless:true}),checks=[]
async function login(context,name){const page=await context.newPage();await page.goto(base);await page.locator('#username').fill(name);await page.locator('#password').fill(secrets.demoPassword);await page.getByRole('button',{name:'登录',exact:true}).click();await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor();return page}
async function post(context,path,data){const csrf=await(await context.request.get(base+'/api/auth/csrf')).json();return context.request.post(base+'/api'+path,{headers:{[csrf.headerName]:csrf.token},data})}
function pass(name){checks.push(name);console.log('PASS '+name)}
try{
 const admin=await browser.newContext(),student=await browser.newContext(),adminPage=await login(admin,'admin'),studentPage=await login(student,'student')
 const stamp=Date.now(),name='增强版验证设备 '+stamp
 assert.equal((await post(admin,'/admin/equipment',{code:'OPS-'+stamp,name,category:'增强验证',location:'测试实验室',status:'AVAILABLE'})).status(),201)
 const devices=await(await admin.request.get(base+'/api/equipment')).json(),device=devices.find(d=>d.name===name)
 await studentPage.reload();await studentPage.getByRole('button',{name:'我的报修',exact:true}).click();await studentPage.getByRole('button',{name:'提交报修',exact:true}).click()
 await studentPage.getByLabel('故障设备').selectOption(String(device.id));await studentPage.getByLabel('故障描述').fill('验证显示屏故障 '+stamp);await studentPage.getByRole('button',{name:'确认提交',exact:true}).click()
 await studentPage.getByRole('status').filter({hasText:'操作已保存'}).waitFor();pass('学生通过页面创建报修并查看工单')
 await adminPage.getByRole('button',{name:'报修与维护',exact:true}).click()
 const ticket=adminPage.locator('article').filter({hasText:name});await ticket.getByRole('button',{name:'开始维修',exact:true}).click()
 await ticket.getByText('维修中',{exact:true}).waitFor()
 const maintained=(await(await admin.request.get(base+'/api/equipment')).json()).find(d=>d.id===device.id);assert.equal(maintained.status,'MAINTENANCE');pass('管理员受理后设备状态联动维护')
 const start=new Date(Date.now()+86400000),end=new Date(start.getTime()+3600000),local=d=>new Date(d.getTime()+28800000).toISOString().slice(0,19)
 assert.equal((await post(student,'/bookings',{equipmentId:device.id,startTime:local(start),endTime:local(end),purpose:'维护期间预约测试'})).status(),409);pass('维修设备拒绝预约')
 await ticket.getByRole('button',{name:'完成维修',exact:true}).click();await adminPage.getByLabel('处理结果',{exact:true}).fill('更换显示模块，验收正常')
 await adminPage.getByLabel('确认设备已修复并恢复可预约').check();await adminPage.getByRole('button',{name:'确认提交',exact:true}).click();await ticket.getByText('已修复',{exact:true}).waitFor()
 const restored=(await(await admin.request.get(base+'/api/equipment')).json()).find(d=>d.id===device.id);assert.equal(restored.status,'AVAILABLE');pass('完成维修通过页面记录结果并恢复设备')
 await adminPage.getByRole('button',{name:'数据工作台',exact:true}).click();await adminPage.getByRole('heading',{name:'近七日预约申请'}).waitFor();assert.equal((await(await admin.request.get(base+'/api/workbench')).json()).scope,'ALL')
 assert.equal((await(await student.request.get(base+'/api/workbench')).json()).scope,'SELF');pass('工作台展示真实统计，用户及管理员口径隔离')
 await mkdir(new URL('../.local/screenshots/',import.meta.url),{recursive:true});await adminPage.screenshot({path:fileURLToPath(new URL('../.local/screenshots/enhanced-dashboard.png',import.meta.url)),fullPage:true})
 await studentPage.setViewportSize({width:390,height:844});assert(await studentPage.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));pass('报修页面在手机宽度无横向溢出')
 await writeFile(new URL('../.local/enhancements-verification.json',import.meta.url),JSON.stringify({at:new Date().toISOString(),checks,deviceCode:device.code},null,2))
}finally{await browser.close()}
