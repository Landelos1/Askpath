import './style.css'
import { shellView } from './views.js'
import { bindSelects, growTextarea } from './controls.js'
import { activeInterview, rememberInterview, loadDraft, saveDraft, clearDraft, storageAvailable } from './interview-storage.js'
import { createReportPoller } from './report-poller.js'

const app = document.querySelector('#app')
const state = {
  jobs: [], resumes: [], interviews: [], interview: null, currentResume: null,
  advice: [], adviceResumeId: null, adviceDraft: '', recommendations: [],
  busy: false, pending: null, submitted: '', draft: '', storageWarning: '', reportPollingError: '', message: '', messageType: 'error',
  view: 'resumes', dialog: null, uploadFile: null, profileDraft: {}, selectedJobId: '', selectedResumeId: '', comparedResumeId: '',
}
let waitingTimer, dialogOpener

async function api(path, options = {}) {
  const response = await fetch(path, { credentials: 'same-origin', ...options })
  const data = await response.json().catch(() => ({}))
  if (!response.ok) throw new Error(data.message || `请求失败（${response.status}）`)
  return data
}
const post = (path, body) => api(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, ...(body === undefined ? {} : { body: JSON.stringify(body) }) })

const reportPoller = createReportPoller({
  load: (id, signal) => api(`/api/interviews/${id}`, { signal }),
  update: interview => {
    if (state.interview?.id !== interview.id || state.view !== 'interview') return
    state.interview = interview
    const record = state.interviews.find(item => item.id === interview.id)
    if (record) record.status = interview.status
    if (interview.status !== 'REPORT_GENERATING' && !state.busy) render()
  },
  error: message => {
    if (state.reportPollingError === message) return
    state.reportPollingError = message
    if (!state.busy) render()
  },
})

function syncReportPolling() {
  if (!document.hidden && state.view === 'interview' && state.interview?.status === 'REPORT_GENERATING') reportPoller.watch(state.interview.id)
  else reportPoller.stop()
}

async function run(action, label = '') {
  if (state.busy) return false
  state.busy = true; state.message = ''; state.messageType = 'error'
  state.pending = label ? { label, started: Date.now() } : null
  render()
  let succeeded = false
  try { await action(); succeeded = true }
  catch (error) { state.message = error.message || '请求失败，请稍后重试' }
  finally {
    state.busy = false; state.pending = null; state.submitted = ''; render()
    if (state.message) document.querySelector('.notice')?.scrollIntoView({ block: 'nearest' })
    else if (succeeded && state.view === 'interview' && state.interview?.status === 'IN_PROGRESS') document.querySelector('#answer')?.focus({ preventScroll: true })
    if (succeeded && state.view === 'advisor') {
      const list = document.querySelector('.advice-list')
      if (list) list.scrollTop = list.scrollHeight
    }
  }
  return succeeded
}

async function refresh() {
  const [jobs, resumes, interviews] = await Promise.all([api('/api/jobs'), api('/api/resumes'), api('/api/interviews')])
  Object.assign(state, { jobs, resumes, interviews })
  state.currentResume = resumes.find(resume => resume.id === state.currentResume?.id) || resumes[0] || null
}

function setView(view, replace = false) {
  state.view = view; state.dialog = null
  const path = view === 'interview' ? `interview/${state.interview.id}` : view
  if (location.hash !== `#/${path}`) history[replace ? 'replaceState' : 'pushState'](null, '', `#/${path}`)
}

function selectInterview(interview, navigate = true) {
  state.interview = interview; state.draft = loadDraft(interview)
  state.reportPollingError = ''
  rememberInterview(interview.id)
  state.storageWarning = storageAvailable() ? '' : '浏览器存储不可用，请在离开前复制回答'
  if (navigate) setView('interview')
}

async function loadAdvice() {
  const id = state.currentResume?.id
  if (id && state.adviceResumeId !== id) {
    state.advice = await api(`/api/resumes/${id}/advice`); state.adviceResumeId = id
  }
}

// 地址对应独立视图，刷新和浏览器前进、后退都能恢复当前工作区。
async function readRoute() {
  const path = location.hash.replace(/^#\//, '').split('/')
  if (path[0] === 'interview') {
    const id = Number(path[1])
    if (state.interviews.some(interview => interview.id === id)) selectInterview(await api(`/api/interviews/${id}`), false)
    else { setView('interviews', true); state.message = '没有找到这场面试，请从记录中选择'; return }
    state.view = 'interview'
  } else state.view = ['resumes', 'interviews', 'advisor'].includes(path[0]) ? path[0] : 'resumes'
  state.dialog = null
  if (state.view === 'advisor') await loadAdvice()
}

function openDialog(name) {
  if (state.busy) return
  dialogOpener = document.activeElement
  state.message = ''; state.messageType = 'error'; state.dialog = name
  if (name === 'upload') state.uploadFile = null
  if (name === 'profile') {
    try { state.profileDraft = JSON.parse(state.currentResume.profileJson || '{}') } catch { state.profileDraft = {} }
  }
  if (name === 'start' && !state.resumes.some(resume => resume.confirmed && String(resume.id) === String(state.selectedResumeId))) {
    state.selectedResumeId = state.currentResume?.confirmed ? String(state.currentResume.id) : String(state.resumes.find(resume => resume.confirmed)?.id || '')
  }
  render()
}

function closeDialog() {
  if (state.busy) return
  state.dialog = null; state.message = ''; render()
  // 渲染后原节点已替换，通过稳定属性恢复到同一操作入口。
  const selector = dialogOpener?.id ? `#${dialogOpener.id}` : ['data-dialog', 'data-edit-resume', 'data-start-resume'].find(attribute => dialogOpener?.hasAttribute(attribute))
  if (selector?.startsWith('#')) document.querySelector(selector)?.focus({ preventScroll: true })
  else if (selector) document.querySelector(`[${selector}="${dialogOpener.getAttribute(selector)}"]`)?.focus({ preventScroll: true })
}

// 等待时只更新计时文字，不重新绘制输入区，也不伪造处理进度。
function updateWait() {
  if (state.pending) app.querySelectorAll('[data-wait-seconds]').forEach(element => { element.textContent = Math.floor((Date.now() - state.pending.started) / 1000) })
}

function render() {
  clearInterval(waitingTimer)
  const bodyScroll = document.querySelector('.dialog-body')?.scrollTop || 0
  document.querySelector('#app-dialog')?.close()
  app.innerHTML = shellView(state)
  document.body.classList.toggle('has-dialog', Boolean(state.dialog))
  bind(); bindSelects(app)
  if (state.busy) app.querySelectorAll('input,textarea,button').forEach(element => { element.disabled = true })
  const dialog = document.querySelector('#app-dialog')
  if (dialog) {
    dialog.showModal()
    dialog.addEventListener('cancel', event => { event.preventDefault(); closeDialog() })
    dialog.addEventListener('click', event => {
      const bounds = dialog.getBoundingClientRect()
      if (event.target === dialog && (event.clientX < bounds.left || event.clientX > bounds.right || event.clientY < bounds.top || event.clientY > bounds.bottom)) closeDialog()
    })
    dialog.querySelectorAll('[data-autogrow]').forEach(growTextarea)
    dialog.querySelector('.dialog-body').scrollTop = bodyScroll
  }
  const conversation = document.querySelector('.conversation-scroll')
  if (conversation) conversation.scrollTop = conversation.scrollHeight
  if (state.pending) { updateWait(); waitingTimer = setInterval(updateWait, 1000) }
  syncReportPolling()
}

async function requestReport() {
  await run(async () => {
    const current = state.interview, updated = await post(`/api/interviews/${current.id}/finish`)
    clearDraft(current.id); selectInterview(updated); await refresh()
  }, '正在提交报告任务')
}

async function submitAnswer() {
  if (state.busy || !state.draft.trim()) return
  const current = state.interview, answer = state.draft.trim()
  saveDraft(current, state.draft); state.submitted = answer
  await run(async () => {
    const updated = await post(`/api/interviews/${current.id}/answers`, { answer, version: current.version })
    clearDraft(current.id); selectInterview(updated)
  }, '正在生成下一题')
}

function chooseFile(file) {
  if (state.busy || !file) return
  state.message = ''; state.messageType = 'error'
  if (!/\.(pdf|docx|jpe?g|png)$/i.test(file.name)) state.message = '请选择 PDF、DOCX、JPG 或 PNG 文件'
  else if (file.size > 5 * 1024 * 1024) state.message = '文件超过 5 MB，请压缩后重试'
  else if (!file.size) state.message = '文件为空，请重新选择'
  state.uploadFile = state.message ? null : file; render()
}

function requireChoice(form, name, message) {
  if (new FormData(form).get(name)) return true
  state.message = message; state.messageType = 'error'; render()
  document.querySelector(`[name="${name}"]`)?.closest('[data-select]')?.querySelector('[role="combobox"]')?.focus()
  return false
}

function bind() {
  app.querySelectorAll('[data-view]').forEach(link => link.addEventListener('click', event => {
    event.preventDefault()
    if (state.busy) return
    state.message = ''; setView(link.dataset.view)
    if (state.view === 'interviews') run(async () => { state.interviews = await api('/api/interviews') })
    else if (state.view === 'advisor') run(loadAdvice)
    else render()
    window.scrollTo({ top: 0 })
  }))
  app.querySelectorAll('[data-dialog]').forEach(button => button.addEventListener('click', () => openDialog(button.dataset.dialog)))
  app.querySelectorAll('[data-close]').forEach(button => button.addEventListener('click', closeDialog))
  app.querySelectorAll('[data-dismiss]').forEach(button => button.addEventListener('click', () => { state.message = ''; render() }))
  app.querySelectorAll('[data-edit-resume]').forEach(button => button.addEventListener('click', () => {
    const resume = state.resumes.find(item => item.id === Number(button.dataset.editResume))
    if (state.currentResume?.id !== resume.id) { state.advice = []; state.adviceResumeId = null; state.adviceDraft = '' }
    state.currentResume = resume; openDialog('profile')
  }))
  app.querySelectorAll('[data-start-resume]').forEach(button => button.addEventListener('click', () => {
    state.selectedResumeId = button.dataset.startResume; state.recommendations = []; openDialog('start')
  }))
  document.querySelector('#resume-file')?.addEventListener('change', event => chooseFile(event.target.files[0]))
  const drop = document.querySelector('#file-drop')
  drop?.addEventListener('dragover', event => { event.preventDefault(); if (!state.busy) drop.classList.add('dragging') })
  drop?.addEventListener('dragleave', () => drop.classList.remove('dragging'))
  drop?.addEventListener('drop', event => { event.preventDefault(); chooseFile(event.dataTransfer.files[0]) })
  document.querySelector('#upload-form')?.addEventListener('submit', event => {
    event.preventDefault()
    if (!state.uploadFile) return
    const data = new FormData(); data.append('file', state.uploadFile)
    run(async () => {
      state.currentResume = await api('/api/resumes', { method: 'POST', body: data })
      state.advice = []; state.adviceResumeId = null; state.adviceDraft = ''; state.recommendations = []; state.uploadFile = null
      await refresh()
      try { state.profileDraft = JSON.parse(state.currentResume.profileJson || '{}') } catch { state.profileDraft = {} }
      state.dialog = 'profile'
    }, '正在提取简历并整理档案')
  })
  document.querySelector('#profile-form')?.addEventListener('input', event => {
    state.profileDraft[event.target.name] = event.target.value; growTextarea(event.target)
  })
  document.querySelector('#profile-form')?.addEventListener('submit', event => {
    event.preventDefault(); const profile = Object.fromEntries(new FormData(event.currentTarget).entries())
    run(async () => {
      state.currentResume = await api(`/api/resumes/${state.currentResume.id}/confirm`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(profile) })
      await refresh(); state.dialog = null; state.message = '简历档案已确认保存'; state.messageType = 'success'
    }, '正在保存简历档案')
  })
  document.querySelector('#advisor-resume')?.addEventListener('change', event => {
    state.currentResume = state.resumes.find(resume => resume.id === Number(event.target.value)) || null
    state.advice = []; state.adviceDraft = ''; state.adviceResumeId = null; run(loadAdvice)
  })
  document.querySelector('#advice-question')?.addEventListener('input', event => { state.adviceDraft = event.target.value })
  app.querySelectorAll('[data-prompt]').forEach(button => button.addEventListener('click', () => {
    state.adviceDraft = button.dataset.prompt; const input = document.querySelector('#advice-question'); input.value = state.adviceDraft; input.focus()
  }))
  document.querySelector('#advice-form')?.addEventListener('submit', event => {
    event.preventDefault(); const question = state.adviceDraft.trim()
    if (!question || !state.currentResume) return
    run(async () => { state.advice = await post(`/api/resumes/${state.currentResume.id}/advice`, { question }); state.adviceDraft = '' }, '正在分析简历并整理建议')
  })
  document.querySelector('#compare-resume')?.addEventListener('change', event => { state.comparedResumeId = event.target.value })
  document.querySelector('#compare-form')?.addEventListener('submit', event => {
    event.preventDefault()
    if (!requireChoice(event.currentTarget, 'previousResumeId', '请选择一份历史简历')) return
    run(async () => {
      state.advice = await post(`/api/resumes/${state.currentResume.id}/compare`, { previousResumeId: Number(state.comparedResumeId) })
      state.adviceResumeId = state.currentResume.id; state.dialog = null
    }, '正在对比两份简历')
  })
  document.querySelector('#recommend')?.addEventListener('click', () => run(async () => {
    state.recommendations = await post(`/api/resumes/${state.selectedResumeId}/recommendations`)
    if (!state.recommendations.length) state.message = '暂时没有合适的岗位推荐，请自行选择'
  }, '正在匹配目标岗位'))
  app.querySelectorAll('[data-recommend-job]').forEach(button => button.addEventListener('click', () => { state.selectedJobId = button.dataset.recommendJob; render() }))
  document.querySelector('#start-form')?.addEventListener('change', event => {
    if (event.target.name === 'jobId') state.selectedJobId = event.target.value
    if (event.target.name === 'resumeId') {
      state.selectedResumeId = event.target.value; state.recommendations = []; render()
      document.querySelector('#start-resume-trigger')?.focus()
    }
  })
  document.querySelector('#start-form')?.addEventListener('submit', async event => {
    event.preventDefault(); const form = event.currentTarget
    if (!requireChoice(form, 'resumeId', '请选择一份已确认的简历') || !requireChoice(form, 'jobId', '请选择目标岗位')) return
    const data = new FormData(form)
    const succeeded = await run(async () => { selectInterview(await post('/api/interviews', { jobId: Number(data.get('jobId')), resumeId: Number(data.get('resumeId')) })); await refresh() }, '正在准备面试')
    if (succeeded) window.scrollTo({ top: 0, behavior: 'smooth' })
  })
  app.querySelectorAll('[data-interview]').forEach(button => button.addEventListener('click', async () => {
    const succeeded = await run(async () => { selectInterview(await api(`/api/interviews/${button.dataset.interview}`)) })
    if (succeeded) window.scrollTo({ top: 0, behavior: 'smooth' })
  }))
  document.querySelector('#answer')?.addEventListener('input', event => {
    state.draft = event.target.value; saveDraft(state.interview, state.draft)
    document.querySelector('#answer-length').textContent = `${state.draft.length} / 5000`
    document.querySelector('#draft-status').textContent = storageAvailable() ? '草稿已保存在本浏览器' : '存储不可用，请复制回答后再离开'
  })
  document.querySelector('#answer')?.addEventListener('keydown', event => { if (!event.isComposing && (event.ctrlKey || event.metaKey) && event.key === 'Enter') { event.preventDefault(); submitAnswer() } })
  document.querySelector('#answer-form')?.addEventListener('submit', event => { event.preventDefault(); submitAnswer() })
  document.querySelector('#finish-form')?.addEventListener('submit', event => {
    event.preventDefault()
    requestReport()
  })
  document.querySelector('#retry-report')?.addEventListener('click', requestReport)
}

window.addEventListener('popstate', () => run(readRoute))
document.addEventListener('visibilitychange', syncReportPolling)
window.addEventListener('pagehide', () => reportPoller.stop())
window.addEventListener('pageshow', syncReportPolling)
render()
// 先建立访客 Cookie，再读取本人记录；预览和测试不需要写入真实业务数据。
run(async () => {
  await api('/api/session'); await refresh()
  const current = state.interviews.find(interview => interview.id === activeInterview()) || state.interviews.find(interview => interview.status === 'IN_PROGRESS')
  if (current) selectInterview(await api(`/api/interviews/${current.id}`), false)
  else rememberInterview(null)
  await readRoute()
}, '正在恢复面试记录')
