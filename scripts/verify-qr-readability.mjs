import {chromium} from '../.tools/browser-check/node_modules/playwright/index.mjs'
import jsQR from '../.tools/browser-check/node_modules/jsqr/dist/jsQR.js'
import pngjs from '../frontend/node_modules/pngjs/lib/png.js'
import {readFile,writeFile} from 'node:fs/promises'
import assert from 'node:assert/strict'
const secret=JSON.parse(await readFile(new URL('../.local/development-secrets.json',import.meta.url),'utf8'))
const browser=await chromium.launch({channel:'msedge',headless:true})
function decode(buffer){const {data,width,height}=pngjs.PNG.sync.read(buffer);return jsQR(new Uint8ClampedArray(data),width,height)?.data}
try{
 const page=await browser.newPage({viewport:{width:1440,height:1000}})
 await page.goto('http://127.0.0.1:5173');await page.locator('#username').fill('admin');await page.locator('#password').fill(secret.demoPassword);await page.getByRole('button',{name:'登录',exact:true}).click();await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor()
 const assets=await(await page.request.get('http://127.0.0.1:5173/api/assets')).json(),asset=assets[0],expected=`http://127.0.0.1:5173/?equipment=${asset.id}`
 await page.getByRole('button',{name:'设备台账',exact:true}).click();await page.getByLabel('检索台账',{exact:true}).fill(asset.code);await page.getByRole('button',{name:'二维码标签',exact:true}).click()
 await page.getByRole('button',{name:'下载 SVG 标签',exact:true}).waitFor()
 const preview=await page.locator('.label-preview > svg').screenshot();assert.equal(decode(preview),expected);console.log('PASS 页面标签二维码独立解码为正确设备地址')
 const popupWait=page.waitForEvent('popup');await page.getByRole('button',{name:'打印标签',exact:true}).click();const popup=await popupWait
 await popup.getByRole('button',{name:'打印此标签',exact:true}).waitFor();const printed=await popup.locator('body > svg').screenshot();assert.equal(decode(printed),expected);console.log('PASS 打印预览二维码独立解码为相同设备地址')
 await writeFile(new URL('../.local/qr-readability.json',import.meta.url),JSON.stringify({at:new Date().toISOString(),checks:['页面标签扫码可解码','打印标签扫码可解码'],equipmentId:asset.id},null,2))
}finally{await browser.close()}
