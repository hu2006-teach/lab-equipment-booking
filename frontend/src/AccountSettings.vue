<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { request } from './api'

const props = defineProps({ user: { type: Object, required: true } })
const emit = defineEmits(['changed'])
const username = ref(props.user.username || '')
const originalUsername = ref(props.user.username || '')
const role = ref('')
const currentPassword = ref(''), newPassword = ref(''), confirmPassword = ref('')
const loading = ref(false), loaded = ref(false), saving = ref(false)
const error = ref(''), fieldErrors = ref({}), passwordCleared = ref(false)
const formElement = ref(null)
const roleName = computed(() => {
  if (role.value) return { ADMIN: '管理员', TEACHER: '教师', STUDENT: '学生', USER: '学生' }[role.value] || role.value
  return props.user.roles?.includes('ROLE_ADMIN') ? '管理员' : props.user.roles?.includes('ROLE_TEACHER') ? '教师' : '学生'
})

async function load() {
  if (loading.value || saving.value) return
  loading.value = true; error.value = ''; fieldErrors.value = {}
  try {
    const account = await request('/account')
    username.value = account.username
    originalUsername.value = account.username
    role.value = account.role
    loaded.value = true
  } catch (e) {
    error.value = e.status === 401 ? '登录状态已失效，请重新登录后修改账号。' : e.message
  } finally {
    loading.value = false
  }
}

async function invalid(field, message) {
  fieldErrors.value = { [field]: message }
  error.value = message
  await nextTick()
  formElement.value?.querySelector('[aria-invalid="true"]')?.focus()
}

async function save() {
  if (saving.value || loading.value || !loaded.value) return
  error.value = ''; fieldErrors.value = {}; passwordCleared.value = false
  const normalized = username.value.trim().toLowerCase()
  if (!/^[a-z][a-z0-9_]{3,31}$/.test(normalized))
    return invalid('username', '登录账号须为4—32位字母、数字或下划线，以字母开头。')
  if (!currentPassword.value)
    return invalid('currentPassword', '请输入当前密码，确认是本人操作。')
  if (newPassword.value) {
    const password = newPassword.value
    if (password.length < 8 || password.length > 64 || !password.trim()
        || new TextEncoder().encode(password).length > 72)
      return invalid('newPassword', '新密码须为8—64个字符，UTF-8编码不超过72字节，不能全部为空白。')
    if (password !== confirmPassword.value)
      return invalid('confirmPassword', '两次输入的新密码不一致。')
  } else if (confirmPassword.value) {
    return invalid('newPassword', '请先填写新密码，或同时清空两项新密码。')
  }
  if (normalized === originalUsername.value && !newPassword.value)
    return invalid('username', '请修改登录账号或填写新密码后再保存。')

  username.value = normalized
  saving.value = true
  try {
    const result = await request('/account', {
      method: 'PUT', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: normalized, currentPassword: currentPassword.value,
        newPassword: newPassword.value, confirmPassword: confirmPassword.value })
    })
    currentPassword.value = ''; newPassword.value = ''; confirmPassword.value = ''
    // The server revokes this session on success. Let the parent return to sign-in without another API call.
    emit('changed', result.username)
  } catch (e) {
    error.value = e.message
    currentPassword.value = ''
    passwordCleared.value = true
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
<section class="account-settings" :aria-busy="loading || saving">
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <div v-if="loading && !loaded" class="module-loading" role="status">
    <div class="skeleton-line"></div><p>正在读取当前账号…</p>
  </div>
  <button v-if="!loaded && !loading" class="secondary" @click="load">重新读取账号</button>

  <form v-if="loaded" ref="formElement" class="panel account-form" novalidate @submit.prevent="save">
    <div class="account-form-heading">
      <h2>修改登录账号与密码</h2>
      <span class="account-role">当前角色：{{ roleName }}</span>
    </div>
    <p class="muted account-intro">可只修改账号、只修改密码，或同时修改。角色和已有预约、审批、报修记录会保留。</p>

    <label for="account-username">登录账号</label>
    <input id="account-username" v-model="username" name="username" autocomplete="username"
      autocapitalize="none" :spellcheck="false" required minlength="4" maxlength="32"
      pattern="[A-Za-z][A-Za-z0-9_]{3,31}" :disabled="saving"
      :aria-invalid="fieldErrors.username ? 'true' : undefined"
      :aria-describedby="fieldErrors.username ? 'account-username-hint account-username-error' : 'account-username-hint'">
    <small id="account-username-hint" class="muted field-hint">4—32位字母、数字或下划线，以字母开头；保存时统一为小写。</small>
    <small v-if="fieldErrors.username" id="account-username-error" class="field-error">{{ fieldErrors.username }}</small>

    <label for="account-current-password">当前密码</label>
    <input id="account-current-password" v-model="currentPassword" type="password" name="currentPassword"
      autocomplete="current-password" required :disabled="saving"
      :aria-invalid="fieldErrors.currentPassword ? 'true' : undefined"
      :aria-describedby="fieldErrors.currentPassword ? 'account-current-password-error' : passwordCleared ? 'account-password-cleared' : undefined">
    <small v-if="fieldErrors.currentPassword" id="account-current-password-error" class="field-error">{{ fieldErrors.currentPassword }}</small>
    <small v-else-if="passwordCleared" id="account-password-cleared" class="muted field-hint">当前密码已清空，请重新输入后再试。</small>

    <div class="new-password-grid">
      <div class="account-field">
        <label for="account-new-password">新密码（可选）</label>
        <input id="account-new-password" v-model="newPassword" type="password" name="newPassword"
          autocomplete="new-password" minlength="8" maxlength="64" :disabled="saving"
          :aria-invalid="fieldErrors.newPassword ? 'true' : undefined"
          :aria-describedby="fieldErrors.newPassword ? 'account-new-password-hint account-new-password-error' : 'account-new-password-hint'">
        <small id="account-new-password-hint" class="muted field-hint">留空保留当前密码。新密码须8—64个字符，UTF-8不超过72字节。</small>
        <small v-if="fieldErrors.newPassword" id="account-new-password-error" class="field-error">{{ fieldErrors.newPassword }}</small>
      </div>
      <div class="account-field">
        <label for="account-confirm-password">确认新密码</label>
        <input id="account-confirm-password" v-model="confirmPassword" type="password" name="confirmPassword"
          autocomplete="new-password" :required="Boolean(newPassword)" minlength="8" maxlength="64" :disabled="saving"
          :aria-invalid="fieldErrors.confirmPassword ? 'true' : undefined"
          :aria-describedby="fieldErrors.confirmPassword ? 'account-confirm-password-error' : undefined">
        <small v-if="fieldErrors.confirmPassword" id="account-confirm-password-error" class="field-error">{{ fieldErrors.confirmPassword }}</small>
      </div>
    </div>

    <div class="account-session-note">
      <strong>保存后重新登录</strong>
      <p>保存成功后会退出当前账号，其他已登录窗口的会话也会失效。请使用修改后的账号和密码重新登录。</p>
    </div>
    <div class="actions"><button :disabled="saving">{{ saving ? '正在保存…' : '保存账号设置' }}</button></div>
  </form>
</section>
</template>

<style scoped>
.account-settings { min-width: 0; }
.account-form { max-width: 820px; }
.account-form-heading { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px 20px; }
.account-form-heading h2 { margin: 0; }
.account-role { font-size: 12px; color: var(--accent); }
.account-intro { margin: 0 0 4px; max-width: 65ch; line-height: 1.9; }
.account-form > label { display: block; }
.field-hint, .field-error { font-size: 12px; line-height: 1.8; }
.field-hint { margin-top: -7px; }
.field-error { color: #933d36; }
.new-password-grid { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 20px; margin-top: 5px; }
.account-field { display: grid; align-content: start; gap: 10px; min-width: 0; }
.account-field label { display: block; }
.account-field .field-hint { margin-top: 0; }
.account-session-note { padding: 17px 19px; background: var(--canvas); border-radius: var(--radius-sm); margin-top: 6px; }
.account-session-note strong { color: var(--ink); font-size: 13px; font-weight: 600; }
.account-session-note p { color: var(--muted); font-size: 13px; margin: 6px 0 0; line-height: 1.85; }
.account-form input[aria-invalid="true"] { border-color: #933d36; }
@media(max-width:680px) {
  .new-password-grid { grid-template-columns: minmax(0,1fr); gap: 18px; }
  .account-form { padding: 23px; }
  .account-form-heading { align-items: flex-start; }
  .account-form-heading h2 { font-size: 20px; }
}
</style>
