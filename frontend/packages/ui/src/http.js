const BASE_URL = (import.meta.env && import.meta.env.VITE_API_BASE) || 'http://localhost:8080'

export class ApiError extends Error {
  constructor(code, message, data, status) {
    super(message)
    this.code = code
    this.data = data
    this.status = status
  }
}

export async function request(path, { method = 'GET', body, token, headers = {} } = {}) {
  const finalHeaders = { ...headers }
  if (body !== undefined) finalHeaders['Content-Type'] = 'application/json'
  if (token) finalHeaders.Authorization = 'Bearer ' + token
  const response = await fetch(BASE_URL + path, {
    method,
    headers: finalHeaders,
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await response.text()
  const payload = text ? JSON.parse(text) : null
  if (!response.ok || (payload && payload.code !== 0)) {
    throw new ApiError(payload?.code ?? response.status, payload?.message ?? '请求失败', payload?.data, response.status)
  }
  return payload ? payload.data : null
}
