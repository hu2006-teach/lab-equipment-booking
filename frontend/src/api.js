export async function request(path, options = {}) {
  let headers = { ...options.headers }
  if (options.method && options.method !== 'GET') {
    const csrfResponse = await fetch('/api/auth/csrf', { credentials: 'same-origin' })
    if (!csrfResponse.ok) throw new Error('无法获取会话凭证，请刷新后重试')
    const csrf = await csrfResponse.json()
    headers[csrf.headerName] = csrf.token
  }
  const response = await fetch(`/api${path}`, { ...options, headers, credentials: 'same-origin' })
  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    const error = new Error(body.message || (response.status === 401 ? '账号密码错误或尚未登录' :
      response.status === 403 ? '操作被拒绝，请检查权限或刷新后重试' : '服务暂不可用，请稍后重试'))
    error.status = response.status
    throw error
  }
  const text = await response.text()
  return text ? JSON.parse(text) : null
}
