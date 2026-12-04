<script setup>
import { ref } from 'vue'
import { request } from './api'
const code=ref(''), password=ref(''), confirm=ref(''), message=ref(''), busy=ref(false)
async function recover() {
  if (password.value!==confirm.value) { message.value='两次输入的密码不一致'; return }
  busy.value=true
  try {
    await request('/auth/recover',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code:code.value,password:password.value})})
    code.value=''; password.value=''; confirm.value=''; message.value='密码已更新，请使用新密码登录。'
  } catch (e) { message.value=e.message } finally { busy.value=false }
}
</script>
<template>
<details><summary>忘记密码</summary><p>联系实验室管理员核实身份，取得一次性恢复码。</p>
  <form @submit.prevent="recover">
    <label>恢复码<input v-model.trim="code" required autocomplete="off" maxlength="64"></label>
    <label>新密码<input v-model="password" type="password" required minlength="8" maxlength="64" autocomplete="new-password"></label>
    <label>确认新密码<input v-model="confirm" type="password" required autocomplete="new-password"></label>
    <button :disabled="busy">重设密码</button><p role="status">{{ message }}</p>
  </form>
</details>
</template>
