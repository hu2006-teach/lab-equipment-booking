<script setup>
import { computed, onMounted, ref } from 'vue'
import { request } from './api'

const props = defineProps({ username: String })
const users = ref([])
const selected = ref(null)
const busy = ref(false)
const error = ref('')
const result = ref('')
const code = ref('')
const roleNames = { STUDENT: '学生', TEACHER: '教师', ADMIN: '管理员' }
const stateNames = { PENDING: '待核准', APPROVED: '已核准', REJECTED: '已驳回' }
const actions = { approve: '核准', reject: '驳回', disable: '停用', enable: '重新启用', recovery: '生成恢复码', role: '调整角色' }
const sorted = computed(() => [...users.value].sort((a,b) => Number(b.membership==='PENDING')-Number(a.membership==='PENDING')))
async function load() { users.value = await request('/admin/users') }
async function refresh() {
  busy.value = true
  try { await load(); error.value = '' } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
function select(user, action) {
  selected.value = { id: user.id, username: user.username, role: user.role, action, note: '' }
  result.value = ''; code.value = ''; error.value = ''
}
async function save() {
  const item = selected.value
  busy.value = true; error.value = ''
  try {
    const path = ['role','recovery'].includes(item.action) ? item.action : 'membership'
    const data = await request(`/admin/users/${item.id}/${path}`, {
      method: path === 'role' ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(item)
    })
    code.value = data?.code || ''
    result.value = item.username + ' · ' + actions[item.action] + '已完成'
    selected.value = null
    await load()
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
onMounted(refresh)
</script>
<template>
<section class="project-module">
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="result" class="success" role="status">{{ result }}</p>
  <div v-if="code" class="panel"><h2>一次性恢复码</h2><p>请私下交给已核实身份的成员，15 分钟内有效。</p><code>{{ code }}</code><button class="secondary" @click="code=''">隐藏</button></div>
  <button class="secondary" :disabled="busy" @click="refresh">刷新成员</button>
  <form v-if="selected" class="panel" @submit.prevent="save">
    <h2>{{ actions[selected.action] }} · {{ selected.username }}</h2>
    <label v-if="selected.action==='role'">角色<select v-model="selected.role"><option v-for="(name,value) in roleNames" :key="value" :value="value">{{ name }}</option></select></label>
    <label v-else>处理说明<textarea v-model.trim="selected.note" required maxlength="500" rows="2"></textarea></label>
    <div class="actions"><button :disabled="busy">确认提交</button><button type="button" class="secondary" :disabled="busy" @click="selected=null">取消</button></div>
  </form>
  <div class="table-scroll" tabindex="0" role="region" aria-label="实验室成员列表"><table><caption>实验室成员</caption><thead><tr><th>账号</th><th>角色</th><th>资格</th><th>操作</th></tr></thead><tbody>
    <tr v-for="u in sorted" :key="u.id"><td>{{ u.username }}</td><td>{{ roleNames[u.role] }}</td><td>{{ u.enabled ? stateNames[u.membership] : '已停用' }}</td><td>
      <div v-if="u.username!==props.username" class="actions">
        <button v-if="u.enabled && u.membership!=='APPROVED'" :disabled="busy" @click="select(u,'approve')">核准</button>
        <button v-if="u.enabled && u.membership==='PENDING'" class="secondary" :disabled="busy" @click="select(u,'reject')">驳回</button>
        <button v-if="u.enabled && u.membership==='APPROVED'" class="secondary" :disabled="busy" @click="select(u,'role')">调整角色</button>
        <button v-if="u.enabled" class="secondary" :disabled="busy" @click="select(u,'recovery')">恢复账号</button>
        <button class="secondary" :disabled="busy" @click="select(u,u.enabled?'disable':'enable')">{{ u.enabled?'停用':'重新启用' }}</button>
      </div><span v-else>当前账号</span>
    </td></tr></tbody></table></div>
</section>
</template>
