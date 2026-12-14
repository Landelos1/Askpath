// 只在本浏览器保存当前面试标识和草稿；访问权限仍由服务端 Cookie 校验。
const activeKey = 'askpath:active-interview'
let available = true

function read(key) {
  try { return JSON.parse(localStorage.getItem(key) || 'null') }
  catch { available = false; return null }
}

function write(key, value) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, JSON.stringify(value))
  } catch { available = false }
}

export const storageAvailable = () => available
export const activeInterview = () => read(activeKey)
export const rememberInterview = id => write(activeKey, id)
export const clearDraft = id => write(`askpath:draft:${id}`, null)
export const saveDraft = (interview, text) => write(`askpath:draft:${interview.id}`, {version:interview.version, text})

// 草稿属于生成它的题目版本，不能把上一题的回答填到下一题。
export function loadDraft(interview) {
  const saved = read(`askpath:draft:${interview.id}`)
  if (interview.status !== 'IN_PROGRESS') { clearDraft(interview.id); return '' }
  if (!saved || typeof saved.text !== 'string') return ''
  if (saved.version === interview.version) return saved.text.slice(0, 5000)
  const lastAnswer = interview.messages.filter(m => m.role === 'USER').at(-1)?.content
  if (lastAnswer === saved.text.trim()) clearDraft(interview.id)
  return ''
}
