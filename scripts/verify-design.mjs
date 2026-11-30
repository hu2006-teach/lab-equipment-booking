import { chromium } from '../.tools/browser-check/node_modules/playwright/index.mjs'
import { readFile, mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'

const base='http://127.0.0.1:5173'
const secrets=JSON.parse(await readFile(new URL('../.local/development-secrets.json',import.meta.url),'utf8'))
const output=new URL('../.local/screenshots/redesign/',import.meta.url)
await mkdir(output,{recursive:true})
const browser=await chromium.launch({channel:'msedge',headless:true})
const checks=[],errors=[]
const pass=name=>{checks.push(name);console.log('PASS '+name)}
try{
 const page=await browser.newPage({viewport:{width:1440,height:1000}})
 page.on('pageerror',e=>errors.push(e.message))
 await page.goto(base)
 await page.getByRole('heading',{name:'登录实验室平台'}).waitFor()
 await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL('login-desktop.png',output)),fullPage:true})
 await page.getByRole('button',{name:'没有账号？立即注册',exact:true}).click()
 await page.getByLabel('确认密码',{exact:true}).waitFor()
 pass('登录与注册页面切换，表单标签保留')
 await page.setViewportSize({width:390,height:844})
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
 await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL('register-mobile.png',output)),fullPage:true})
 await page.getByRole('button',{name:'已有账号，返回登录',exact:true}).click()
 await page.locator('#username').fill('admin');await page.locator('#password').fill(secrets.demoPassword)
 await page.getByRole('button',{name:'登录',exact:true}).click()
 await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor()
 await page.setViewportSize({width:1440,height:1000})
 const data=await(await page.request.get(base+'/api/equipment')).json()
 assert.equal(await page.locator('.equipment-card').count(),data.length)
 await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL('equipment-desktop.png',output)),fullPage:true})
 await page.setViewportSize({width:1440,height:1100})
 await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL('equipment-preview.png',output))})
 await page.getByRole('combobox',{name:'设备状态筛选'}).selectOption('AVAILABLE')
 assert.equal(await page.locator('.equipment-card').count(),data.filter(d=>d.status==='AVAILABLE').length)
 await page.getByRole('combobox',{name:'设备状态筛选'}).selectOption('ALL')
 if(data.length){
  await page.locator('.category-tabs').getByRole('button',{name:data[0].category,exact:true}).click()
  assert.equal(await page.locator('.equipment-card').count(),data.filter(d=>d.category===data[0].category).length)
 }
 await page.getByLabel('检索设备',{exact:true}).fill('no-match-'+Date.now())
 await page.getByRole('heading',{name:'没有找到匹配的设备'}).waitFor()
 await page.getByRole('button',{name:'清除筛选',exact:true}).click()
 assert.equal(await page.locator('.equipment-card').count(),data.length)
 pass('真实设备数量、分类与状态筛选、空结果及清除筛选')
 for(const [tab,file] of [['数据工作台','dashboard'],['预约管理','bookings'],['报修与维护','maintenance'],['设备资源','equipment']]){
  await page.getByRole('button',{name:tab,exact:true}).click()
  assert.equal(await page.getByRole('button',{name:tab,exact:true}).getAttribute('aria-current'),'page')
  if(tab==='数据工作台')await page.getByRole('heading',{name:'近七日预约申请'}).waitFor()
  await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL(file+'-desktop.png',output)),fullPage:true})
  for(const width of [390,768]){
   await page.setViewportSize({width,height:1000})
   assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),`${tab} overflow ${width}`)
  }
  await page.setViewportSize({width:390,height:844})
  await page.mouse.move(0,0); await page.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished.catch(()=>{})))); await page.evaluate(()=>window.scrollTo(0,0)); await page.screenshot({path:fileURLToPath(new URL(file+'-mobile.png',output)),fullPage:true})
  await page.setViewportSize({width:1440,height:1000})
 }
 pass('四个业务页面导航高亮、390/768 宽度无横向溢出')
 await page.getByRole('button',{name:'新增设备',exact:true}).click()
 await page.getByLabel('设备编号',{exact:true}).waitFor()
 assert(await page.getByLabel('设备编号',{exact:true}).evaluate(el=>document.activeElement===el))
 await page.setViewportSize({width:390,height:844})
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
 pass('打开设备表单自动聚焦，手机宽度可用')
 assert.deepEqual(errors,[])
 pass('浏览器无未捕获的脚本错误')
 await writeFile(new URL('../.local/design-verification.json',import.meta.url),JSON.stringify({at:new Date().toISOString(),checks},null,2))
}finally{await browser.close()}
