import { chromium } from '../.tools/browser-check/node_modules/playwright/index.mjs'
import assert from 'node:assert/strict'
import {randomBytes} from 'node:crypto'
const browser=await chromium.launch({channel:'msedge',headless:true})
try{
  const context=await browser.newContext(),page=await context.newPage()
  const username='reg_'+Date.now(),password=randomBytes(12).toString('hex')
  await page.goto('http://127.0.0.1:5173')
  await page.getByRole('button',{name:'没有账号？立即注册'}).click()
  await page.getByLabel('账号',{exact:true}).fill(username)
  await page.getByLabel('密码',{exact:true}).fill(password)
  await page.getByLabel('确认密码',{exact:true}).fill(password)
  await page.getByRole('button',{name:'注册账号',exact:true}).click()
  await page.getByRole('status').filter({hasText:'注册成功'}).waitFor()
  await page.getByLabel('密码',{exact:true}).fill(password)
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await page.getByRole('heading',{name:'发现可用的实验设备'}).waitFor()
  const me=await (await context.request.get('http://127.0.0.1:5173/api/auth/me')).json()
  assert.equal(me.username,username);assert.deepEqual(me.roles,['ROLE_USER'])
  assert.equal(await page.getByRole('button',{name:'新增设备',exact:true}).count(),0)
  await page.getByRole('button',{name:username+' · 退出'}).click()
  await page.getByRole('heading',{name:'登录实验室平台'}).waitFor()
  console.log('PASS real-browser registration, custom-password login, USER role and logout')
}finally{await browser.close()}
