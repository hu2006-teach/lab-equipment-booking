// Audit an isolated, authenticated headless browser. Never touches the user's browser.
import {chromium} from '../.tools/browser-check/node_modules/playwright/index.mjs'
import {readFile,writeFile,mkdir} from 'node:fs/promises'
import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

const execute=promisify(execFile), base='http://127.0.0.1:5173'
const root=new URL('../',import.meta.url)
const engine=fileURLToPath(new URL('.tools/impeccable/bin/0.1.25/impeccable.exe',root))
const secrets=JSON.parse(await readFile(new URL('.local/development-secrets.json',root),'utf8'))
const output=new URL('.local/impeccable/',root)
await mkdir(output,{recursive:true})
const context=await chromium.launchPersistentContext(fileURLToPath(new URL('.local/impeccable-audit-browser/',root)),{
 channel:'msedge',headless:true,args:['--remote-debugging-port=9442'],viewport:{width:1440,height:1000}
})
const page=context.pages()[0],results=[],checks=[]
const pass=name=>{checks.push(name);console.log('PASS '+name)}
const errors=[];page.on('pageerror',e=>errors.push(e.message))
async function scan(label){
 let stdout
 try{({stdout}=await execute(engine,['detect','--cdp','9442','--target','127.0.0.1:5173','--json'],{timeout:60000,maxBuffer:4*1024*1024}))}
 catch(e){if(e.code!==2)throw e;stdout=e.stdout}
 const findings=JSON.parse(stdout)
 results.push({label,findings});console.log(`SCAN ${label}: ${findings.length} finding(s)`)
}
try{
 await context.clearCookies()
 let release
 const gate=new Promise(resolve=>release=resolve)
 await page.route('**/api/auth/me',async route=>{await gate;await route.continue()})
 await page.goto(base)
 await page.getByRole('status',{name:'正在加载工作空间'}).waitFor()
 release()
 await page.getByRole('heading',{name:'登录实验室平台'}).waitFor()
 await page.unrouteAll({behavior:'wait'})
 pass('会话检查期间显示工作空间加载状态')
 await page.keyboard.press('Tab')
 assert(await page.locator('.skip-link').evaluate(el=>document.activeElement===el))
 pass('键盘首次 Tab 到达可见的跳转主要内容链接')
 await page.locator('#username').fill('admin');await page.locator('#password').fill(secrets.demoPassword)
 await page.getByRole('button',{name:'登录',exact:true}).click()
 await page.getByRole('heading',{name:'设备资源'}).waitFor()
 const first=page.locator('.equipment-card').last()
 const code=await first.locator('.code').innerText(),art=await first.locator('.equipment-art').evaluate(el => el.getAttribute('src') || el.innerHTML)
 await page.getByLabel('检索设备',{exact:true}).fill(code)
 assert.equal(await page.locator('.equipment-card').first().locator('.equipment-art').evaluate(el => el.getAttribute('src') || el.innerHTML),art)
 await page.getByLabel('检索设备',{exact:true}).fill('')
 pass('同一设备在筛选前后保持相同示意图')
 for(const [name,id] of [['设备资源','equipment'],['数据工作台','overview'],['预约管理','bookings'],['报修与维护','maintenance']]){
  if(await page.locator('.menu-toggle').isVisible())await page.locator('.menu-toggle').click()
  await page.getByRole('button',{name,exact:true}).click()
  if(id==='overview')await page.getByRole('heading',{name:'近七日预约申请'}).waitFor()
  if(id==='maintenance')await page.locator('.operations[aria-busy="false"]').waitFor()
  for(const width of [1440,390,320]){
   await page.setViewportSize({width,height:width===1440?1000:844})
   assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),`${name}: overflow at ${width}`)
   const small=await page.locator('button:visible').evaluateAll(nodes=>nodes.filter(el=>el.getBoundingClientRect().height<43.5).map(el=>el.innerText))
   assert.deepEqual(small,[],`${name}: undersized touch targets at ${width}`)
   if(width!==320)await scan(`${id}-${width}`)
  }
  await page.screenshot({path:fileURLToPath(new URL(id+'-320.png',output)),fullPage:true})
 }
 pass('四个业务页面在 1440/390/320 宽度无横向溢出，按钮高度至少 44px')
 await page.route('**/api/workbench',async route=>route.fulfill({status:503,contentType:'application/json',body:JSON.stringify({message:'验证：服务暂时不可用，请刷新重试'})}))
 if(await page.locator('.menu-toggle').isVisible())await page.locator('.menu-toggle').click()
 await page.getByRole('button',{name:'数据工作台',exact:true}).click()
 await page.getByRole('alert').filter({hasText:'服务暂时不可用'}).waitFor()
 await page.unroute('**/api/workbench')
 await page.getByRole('button',{name:'刷新数据',exact:true}).click()
 await page.getByRole('heading',{name:'近七日预约申请'}).waitFor()
 pass('数据请求失败有明确提示，可通过刷新恢复')
 assert.deepEqual(errors,[])
 await writeFile(new URL('verification.json',output),JSON.stringify({at:new Date().toISOString(),checks,results},null,2))
 const findings=results.flatMap(run=>run.findings.filter(f=>!f.advisory&&f.severity!=='advisory').map(f=>({page:run.label,rule:f.antipattern,selector:f.selector})))
 assert.deepEqual(findings,[],'Impeccable reported unresolved primary findings')
 pass('Impeccable 对八个登录后页面视图的扫描无主要问题')
}finally{await context.close()}
