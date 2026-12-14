export const escapeHtml = value => String(value ?? '').replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch])
const text = value => value == null ? '' : typeof value === 'string' ? value : JSON.stringify(value, null, 2)
const date = value => value ? String(value).replace('T', ' ').slice(0, 16) : '刚刚'
const profileOf = resume => { try { return JSON.parse(resume?.profileJson || '{}') } catch { return {} } }
const paths = {
  file: '<path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z"/><path d="M14 2v6h6M8 13h8M8 17h5"/>',
  chat: '<path d="M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l-3 2V11.5a10 10 0 0 1 20 0Z"/><path d="M7 9h8M7 13h5"/>',
  spark: '<path d="m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5ZM20 2v4M18 4h4"/>',
  arrow: '<path d="M4 12h16m-6-6 6 6-6 6"/>', plus: '<path d="M12 5v14M5 12h14"/>',
  upload: '<path d="M12 16V3m-5 5 5-5 5 5M4 16v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4"/>',
  close: '<path d="m6 6 12 12M6 18 18 6"/>', chevron: '<path d="m6 9 6 6 6-6"/>', check: '<path d="m5 12 4 4L19 6"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  shield: '<path d="M12 3 4 6v6c0 4 8 9 8 9s8-5 8-9V6Z"/><path d="m8 12 3 3 5-6"/>',
  edit: '<path d="m16 3 5 5-12 12-6 1 1-6ZM13 6l5 5"/>', compare: '<path d="M9 3H4v14h5m6-10h5v14h-5M12 3v18"/>', play: '<path d="m9 5 11 7-11 7Z"/>',
}
export const icon = name => `<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths[name] || paths.file}</svg>`
const badge = (label, active = false) => `<span class="badge ${active ? 'badge-accent' : ''}">${active ? '<i></i>' : ''}${label}</span>`
const empty = (title, description, action = '') => `<div class="empty-state"><span class="empty-icon">${icon('spark')}</span><h2>${title}</h2><p>${description}</p>${action}</div>`

// 选择器保留表单字段，弹出层和键盘交互由 controls.js 统一处理。
function selectField({ id, name = id, label, placeholder, options, value = '', required = false }) {
  const selected = options.find(option => String(option.value) === String(value))
  return `<div class="field select-field" data-select id="${id}"><label id="${id}-label" for="${id}-trigger">${label}${required ? '<span class="required">*</span>' : ''}</label><input type="hidden" name="${name}" value="${escapeHtml(selected?.value || '')}"><button type="button" id="${id}-trigger" class="select-trigger ${selected ? '' : 'placeholder'}" role="combobox" aria-haspopup="listbox" aria-expanded="false" aria-controls="${id}-options" aria-labelledby="${id}-label ${id}-value" ${required ? 'aria-required="true"' : ''}><span id="${id}-value">${escapeHtml(selected?.label || placeholder)}</span>${icon('chevron')}</button><div class="select-options" role="listbox" id="${id}-options" aria-labelledby="${id}-label" hidden>${options.length ? options.map((option, index) => `<div class="select-option" role="option" id="${id}-option-${index}" aria-selected="${String(option.value) === String(value)}" data-value="${escapeHtml(option.value)}"><span>${escapeHtml(option.label)}${option.description ? `<small>${escapeHtml(option.description)}</small>` : ''}</span>${icon('check')}</div>`).join('') : '<p class="select-empty">暂无可选内容</p>'}</div></div>`
}

export function shellView(state) {
  const navigation = [['resumes', 'file', '简历档案'], ['interviews', 'chat', '模拟面试'], ['advisor', 'spark', '简历顾问']]
  const currentLabel = state.view === 'interview' ? (state.interview?.status === 'FINISHED' ? '面试报告' : '面试工作区') : navigation.find(([view]) => view === state.view)?.[2]
  return `<aside class="sidebar"><a class="brand" href="#/resumes" data-view="resumes" aria-label="问途首页"><span class="brand-mark">${icon('spark')}</span><span>问途 <small>AskPath</small></span></a><div class="nav-caption">我的工作台</div><nav aria-label="工作区导航">${navigation.map(([view, symbol, label]) => `<a href="#/${view}" data-view="${view}" class="nav-item ${state.view === view ? 'active' : ''}" ${state.view === view ? 'aria-current="page"' : ''}>${icon(symbol)}<span>${label}</span>${view === 'resumes' ? `<small>${state.resumes.length}</small>` : ''}</a>`).join('')}${state.interview && state.interview.status !== 'FINISHED' ? `<a href="#/interview/${state.interview.id}" data-view="interview" class="nav-item ongoing ${state.view === 'interview' ? 'active' : ''}"><i class="live-dot"></i><span>${state.interview.status === 'IN_PROGRESS' ? '继续当前面试' : '查看当前报告'}</span>${icon('arrow')}</a>` : ''}</nav><div class="sidebar-bottom"><div class="guest-avatar">访</div><div><strong>访客工作台</strong><p>记录保存在当前浏览器身份下</p></div></div></aside>
    <div class="app-content"><header class="topbar"><div><span>工作台</span><span class="breadcrumb">/</span><strong>${currentLabel}</strong></div><span class="private-note">${icon('shield')}免登录 · 自动保存记录</span></header><main id="main-content" class="view-${state.view}">${state.message && !state.dialog ? noticeView(state) : ''}${state.view === 'interview' && state.interview ? workspaceView(state) : state.view === 'advisor' ? advisorView(state) : state.view === 'interviews' ? interviewsView(state) : resumesView(state)}</main><footer>ASKPATH <span>简历管理 · 模拟面试 · 面试报告</span></footer></div>${dialogView(state)}${state.pending && state.view !== 'interview' ? `<div class="global-pending" role="status"><span class="spinner"></span><span>${escapeHtml(state.pending.label)}<small>已等待 <span data-wait-seconds>0</span> 秒</small></span></div>` : ''}`
}

export function noticeView(state) {
  return `<div class="notice ${state.messageType === 'success' ? 'success' : ''}" role="${state.messageType === 'success' ? 'status' : 'alert'}"><span>${escapeHtml(state.message)}</span><button type="button" data-dismiss class="icon-button" aria-label="关闭提示">${icon('close')}</button></div>`
}

function resumesView(state) {
  const confirmed = state.resumes.filter(resume => resume.confirmed).length
  return `<section class="page-heading"><div><span class="eyebrow">RESUME LIBRARY</span><h1>简历管理</h1><p>上传、核对和管理简历，用于模拟面试与修改建议。</p></div><button type="button" data-dialog="start">开始模拟面试${icon('arrow')}</button></section>
    <div class="overview-strip"><div>${icon('file')}<strong>${state.resumes.length}</strong><span>份简历档案</span></div><div>${icon('check')}<strong>${confirmed}</strong><span>份已确认</span></div><div>${icon('chat')}<strong>${state.interviews.filter(i => i.status === 'FINISHED').length}</strong><span>场已完成面试</span></div><span class="overview-note">已确认的简历可用于面试</span></div>
    <section class="library"><div class="section-heading"><div><h2>我的简历<span class="count">${state.resumes.length}</span></h2><p>上传后请核对解析结果。</p></div><button type="button" class="secondary" data-dialog="upload">${icon('plus')}上传简历</button></div><div class="resume-grid">${state.resumes.map(resume => {
      const profile = profileOf(resume)
      const summary = text(profile.projects || profile.experience || profile.skills || '简历已解析，请查看并核对内容。')
      return `<article class="resume-card"><div class="resume-card-top"><span class="document-icon">${icon('file')}<small>${escapeHtml(resume.fileName.split('.').at(-1).toUpperCase())}</small></span><div class="resume-identity"><h3 title="${escapeHtml(resume.fileName)}">${escapeHtml(resume.fileName)}</h3><p class="resume-date">${icon('clock')}${date(resume.createdAt)}</p></div></div><p class="resume-excerpt">${escapeHtml(summary.slice(0, 200))}</p><div class="resume-card-footer"><button type="button" class="text-button" data-edit-resume="${resume.id}">${icon('edit')}查看与编辑</button>${badge(resume.confirmed ? '已确认' : '待核对', resume.confirmed)}<button type="button" class="card-next" ${resume.confirmed ? `data-start-resume="${resume.id}" aria-label="使用 ${escapeHtml(resume.fileName)} 开始面试"` : `data-edit-resume="${resume.id}" aria-label="核对 ${escapeHtml(resume.fileName)}"`}>${icon('arrow')}</button></div></article>`
    }).join('')}</div></section>`
}

const statusLabel = status => ({ IN_PROGRESS: '进行中', REPORT_GENERATING: '报告生成中', REPORT_FAILED: '报告生成失败', FINISHED: '已完成' })[status] || status

function interviewsView(state) {
  return `<section class="page-heading"><div><span class="eyebrow">INTERVIEW HISTORY</span><h1>模拟面试</h1><p>继续未完成的面试，或查看历史问答、评分与改进建议。</p></div><button type="button" data-dialog="start">${icon('plus')}新的模拟面试</button></section>
    <section class="card interview-list"><div class="section-heading"><h2>面试记录<span class="count">${state.interviews.length}</span></h2><span class="hint">${state.interviews.filter(i => i.status === 'IN_PROGRESS').length} 场进行中</span></div>${state.interviews.length ? state.interviews.map(interview => {
      const finished = interview.status === 'FINISHED', resume = state.resumes.find(r => r.id === interview.resume_id)
      return `<article class="interview-row"><span class="row-icon ${finished ? '' : 'accent'}">${icon(finished ? 'file' : 'chat')}</span><div class="interview-info"><h3>${escapeHtml(interview.job_name || '模拟面试')}</h3><p>${escapeHtml(resume?.fileName || '简历档案')}<span>·</span>${date(interview.created_at)}</p></div>${badge(statusLabel(interview.status), interview.status === 'IN_PROGRESS')}<button type="button" class="secondary" data-interview="${interview.id}">${interview.status === 'IN_PROGRESS' ? '继续面试' : '查看报告'}${icon('arrow')}</button></article>`
    }).join('') : empty('暂无面试记录', '选择已确认的简历和目标岗位，开始一问一答的模拟面试。', '<button type="button" data-dialog="start">开始模拟面试</button>')}</section>`
}

function advisorView(state) {
  const resume = state.currentResume
  return `<section class="page-heading"><div><span class="eyebrow">RESUME ADVISOR</span><h1>简历顾问</h1><p>获取简历修改建议，对比不同版本的内容变化。</p></div>${resume ? `<button type="button" class="secondary" data-edit-resume="${resume.id}">${icon('edit')}查看简历</button>` : ''}</section><div class="advisor-layout"><aside class="card advisor-context"><span class="eyebrow">当前简历</span>${selectField({ id: 'advisor-resume', label: '选择一份简历', placeholder: '请选择简历', options: state.resumes.map(r => ({ value: r.id, label: r.fileName })), value: resume?.id })}<p class="hint">对话按简历保存，切换后可继续查看和提问。</p><div class="context-divider"></div><h3>简历版本对比</h3><p class="hint">选择历史版本，分析表达与经历的变化。</p><button type="button" class="secondary full-width" data-dialog="compare" ${!resume || state.resumes.length < 2 ? 'disabled' : ''}>${icon('compare')}对比历史简历</button></aside><section class="card advisor-chat" aria-busy="${state.busy}"><div class="advisor-chat-heading"><span class="advisor-avatar">${icon('spark')}</span><div><h2>简历顾问</h2><p>${resume ? escapeHtml(resume.fileName) : '请选择要分析的简历'}</p></div><span class="badge">AI</span></div><div class="advice-list">${state.advice.length ? state.advice.map(message => bubble(message, '简历顾问')).join('') : `<div class="advisor-welcome">${icon('spark')}<h2>简历修改建议</h2><p>选择下方问题，或输入需要检查的内容。</p><div class="prompt-list">${['检查项目经历的描述并给出修改建议', '帮我检查简历中不够清楚的表达', '针对目标岗位，我还需要补充什么？'].map(question => `<button type="button" class="prompt-button" data-prompt="${question}" ${!resume ? 'disabled' : ''}>${question}${icon('arrow')}</button>`).join('')}</div></div>`}</div><form id="advice-form" class="advice-composer"><label class="sr-only" for="advice-question">你的问题</label><textarea id="advice-question" name="question" rows="3" maxlength="5000" required placeholder="描述你想改进的地方…" ${!resume ? 'disabled' : ''}>${escapeHtml(state.adviceDraft)}</textarea><div><span class="hint">建议仅供参考，请结合实际经历判断。</span><button ${!resume ? 'disabled' : ''}>发送${icon('arrow')}</button></div></form></section></div>`
}

const bubble = (message, assistant = '面试官') => `<div class="bubble ${message.role === 'USER' ? 'mine' : ''}"><small>${message.role === 'USER' ? '我' : assistant}</small><p>${escapeHtml(message.content)}</p></div>`

export function workspaceView(state) {
  const interview = state.interview, finished = interview.status === 'FINISHED', inProgress = interview.status === 'IN_PROGRESS'
  const job = state.jobs.find(j => j.id === interview.jobId)?.name || '模拟面试', resume = state.resumes.find(r => r.id === interview.resumeId)
  const question = inProgress ? interview.messages.at(-1) : null, history = inProgress ? interview.messages.slice(0, -1) : interview.messages
  const target = interview.targetAnswers || 24, answered = interview.answered || 0
  const historyCount = history.filter(message => message.role === 'USER').length
  return `<section class="page-heading workspace-heading"><div><span class="eyebrow">${finished ? 'INTERVIEW REPORT' : 'MOCK INTERVIEW'}</span><h1>${escapeHtml(job)}</h1><p>${escapeHtml(resume?.fileName || '已确认的简历')}<span class="heading-dot">·</span>${inProgress ? '文字模拟面试' : '面试已结束'}</p></div>${badge(statusLabel(interview.status), inProgress)}</section><div class="workspace"><aside class="workspace-aside"><section class="card progress-card"><span class="eyebrow">面试进度</span><div class="answer-count"><strong>${answered}</strong><span>次回答</span></div><div class="progress-track" role="progressbar" aria-label="面试进度" aria-valuemin="0" aria-valuemax="${target}" aria-valuenow="${Math.min(answered, target)}"><i style="width:${Math.min(100, answered / target * 100)}%"></i></div><p class="hint">已完成 ${answered} / ${target} 次建议交流，可根据交流情况提前结束或继续。</p></section><p class="workspace-tip">${icon('shield')}${inProgress ? '回答草稿自动保存在本浏览器中，回来后可以继续。' : '问答和报告状态已保存，刷新页面后可继续查看。'}</p></aside><section class="workspace-main" id="conversation" aria-busy="${state.busy}">${finished ? reportView(interview.report) : !inProgress ? reportStatusView(state) : `<section class="card conversation-card" aria-label="问答记录"><div class="conversation-heading"><h2>问答记录</h2><span>${historyCount} 次回答</span></div><div class="conversation-scroll"><div class="messages">${history.map(message => bubble(message)).join('')}</div><section class="card question-card"><div class="question-meta"><span class="question-label">${icon('spark')}面试官提问</span><span>第 ${Number(answered) + 1} 次交流</span></div><h2 id="current-question">${escapeHtml(question?.content || '')}</h2>${interview.suggestFinish ? '<div class="finish-suggestion">主要考察方向已覆盖，可结束面试生成报告，或继续回答。</div>' : ''}</section></div></section><section class="card answer-card"><div class="answer-heading"><h2>你的回答</h2><span class="draft-status" id="draft-status">${escapeHtml(state.storageWarning || (state.draft ? '草稿已保存在本浏览器' : '输入时自动保存草稿'))}</span></div>${state.submitted ? `<div class="submitted-answer"><small>正在提交的回答</small><p>${escapeHtml(state.submitted)}</p></div>` : ''}<form id="answer-form"><label class="sr-only" for="answer">回答当前问题</label><textarea id="answer" name="answer" required maxlength="5000" rows="7" placeholder="输入你的回答…">${escapeHtml(state.draft)}</textarea><div class="answer-meta"><span>Ctrl / ⌘ + Enter 提交</span><span id="answer-length">${state.draft.length} / 5000</span></div>${state.pending ? `<div class="pending-status" role="status"><span class="spinner"></span><div><strong>${escapeHtml(state.pending.label)}</strong><p>已等待 <span data-wait-seconds>0</span> 秒，完成后会自动显示结果。</p></div></div>` : ''}<div class="actions"><button type="submit">${state.pending ? '处理中…' : '提交回答'}${icon('arrow')}</button><button type="button" class="secondary" data-dialog="finish" ${!(answered > 0) ? 'disabled' : ''}>结束并生成报告</button></div></form></section>`}${!inProgress && history.length ? `<details class="card transcript" ${finished ? 'open' : ''}><summary>问答记录<span>${answered} 次回答</span>${icon('chevron')}</summary><div class="messages">${history.map(message => bubble(message)).join('')}</div></details>` : ''}</section></div>`
}

function reportStatusView(state) {
  const failed = state.interview.status === 'REPORT_FAILED'
  return `<section class="card report-status" role="status" aria-live="polite"><div class="pending-status">${failed ? icon('file') : '<span class="spinner"></span>'}<div><h2>${failed ? '报告生成失败' : '报告生成中'}</h2><p>${failed ? '问答记录已保留，可稍后重新生成报告。' : '正在汇总评分与改进建议，完成后会自动显示。可以离开页面，稍后从面试记录中查看。'}</p></div></div>${state.reportPollingError ? `<p class="hint">${escapeHtml(state.reportPollingError)}</p>` : ''}${failed ? '<button type="button" id="retry-report">重新生成报告</button>' : ''}</section>`
}

// 编辑、上传和面试准备各自使用弹窗，长文本独占一行，正文在弹窗内滚动。
export function dialogView(state) {
  if (!state.dialog) return ''
  const resume = state.currentResume
  let title, subtitle, body, footer, form, wide = false
  if (state.dialog === 'upload') {
    title = '上传简历'; subtitle = '自动提取简历内容，解析后可核对和修改。'; form = 'upload-form'
    body = `<form id="upload-form"><label class="file-drop ${state.uploadFile ? 'has-file' : ''}" id="file-drop" for="resume-file"><input id="resume-file" class="sr-only file-input" type="file" accept=".pdf,.docx,.jpg,.jpeg,.png" aria-describedby="upload-hint"><span class="drop-icon">${icon(state.uploadFile ? 'file' : 'upload')}</span><strong>${state.uploadFile ? escapeHtml(state.uploadFile.name) : '点击选择，或将文件拖到这里'}</strong><p>${state.uploadFile ? `${(state.uploadFile.size / 1024).toFixed(0)} KB · 点击重新选择` : '支持 PDF、DOCX、JPG、PNG，最大 5 MB'}</p><span class="secondary file-pick">${state.uploadFile ? '重新选择文件' : '选择简历文件'}</span></label><p id="upload-hint" class="privacy-hint">${icon('shield')}简历内容会发送给配置的 AI 模型用于解析，完成后请核对信息。</p></form>`
    footer = `<button type="button" class="secondary" data-close>取消</button><button type="submit" form="${form}" ${!state.uploadFile ? 'disabled' : ''}>上传并解析${icon('arrow')}</button>`
  } else if (state.dialog === 'profile' && resume) {
    title = '核对简历档案'; subtitle = resume.fileName; form = 'profile-form'; wide = true
    const labels = { name: ['姓名', '填写你的姓名'], education: ['教育经历', '学校、专业与在校经历'], experience: ['工作 / 实习经历', '补充职责、贡献与结果'], projects: ['项目经历', '详细描述背景、你的工作和成果'], skills: ['专业技能', '整理你掌握的技术与能力'], other: ['其他信息', '补充证书、荣誉等信息'] }
    body = `<div class="editor-note">${icon('file')}核对 AI 提取结果，确认后的这份档案将用于面试和简历建议。</div><form id="profile-form" class="profile-editor">${Object.entries(labels).map(([key, [label, hint]]) => `<div class="field ${key === 'name' ? 'name-field' : ''}"><label for="profile-${key}">${label}</label><textarea id="profile-${key}" name="${key}" rows="${key === 'name' ? 1 : key === 'projects' ? 7 : key === 'skills' ? 5 : 3}" data-autogrow placeholder="${hint}">${escapeHtml(text(state.profileDraft[key]))}</textarea></div>`).join('')}</form>`
    footer = `<span class="dialog-footnote">保存后才会更新简历档案</span><button type="button" class="secondary" data-close>取消</button><button type="submit" form="${form}">${icon('check')}确认并保存</button>`
  } else if (state.dialog === 'start') {
    title = '开始模拟面试'; subtitle = '选择已确认的简历和目标岗位。'; form = 'start-form'
    body = `<div class="session-intro"><span>${icon('chat')}</span><div><strong>文字问答面试</strong><p>根据简历和岗位提问，结束后生成评分与改进建议。</p></div></div><form id="start-form">${selectField({ id: 'start-resume', name: 'resumeId', label: '使用简历', placeholder: '选择一份已确认的简历', required: true, options: state.resumes.filter(r => r.confirmed).map(r => ({ value: r.id, label: r.fileName })), value: state.selectedResumeId })}${!state.resumes.some(r => r.confirmed) ? '<p class="hint">请先上传并确认简历。<button type="button" class="inline-button" data-dialog="upload">去上传</button></p>' : ''}${selectField({ id: 'start-job', name: 'jobId', label: '目标岗位', placeholder: '请选择目标岗位', required: true, options: state.jobs.map(j => ({ value: j.id, label: j.name })), value: state.selectedJobId })}<button type="button" id="recommend" class="recommend-button" ${!state.selectedResumeId ? 'disabled' : ''}>${icon('spark')}根据简历推荐岗位</button>${state.recommendations.length ? `<div class="recommendations">${state.recommendations.map(r => `<button type="button" class="recommendation ${Number(state.selectedJobId) === r.jobId ? 'selected' : ''}" data-recommend-job="${r.jobId}"><strong>${escapeHtml(r.name)}${icon('arrow')}</strong><p>${escapeHtml(r.reason)}</p></button>`).join('')}</div>` : ''}</form><p class="hint session-hint">建议约 24 次回答；你可以根据交流情况提前结束或继续。</p>`
    footer = `<button type="button" class="secondary" data-close>取消</button><button type="submit" form="${form}" ${!state.resumes.some(r => r.confirmed) ? 'disabled' : ''}>进入面试${icon('arrow')}</button>`
  } else if (state.dialog === 'compare' && resume) {
    title = '对比简历版本'; subtitle = `当前版本：${resume.fileName}`; form = 'compare-form'
    body = `<form id="compare-form">${selectField({ id: 'compare-resume', name: 'previousResumeId', label: '选择要对比的历史版本', placeholder: '选择另一份简历', required: true, options: state.resumes.filter(r => r.id !== resume.id).map(r => ({ value: r.id, label: r.fileName, description: date(r.createdAt) })), value: state.comparedResumeId })}<p class="hint">分析结果会保存在当前简历的顾问对话中。</p></form>`
    footer = `<button type="button" class="secondary" data-close>取消</button><button type="submit" form="${form}">分析变化${icon('arrow')}</button>`
  } else if (state.dialog === 'finish') {
    title = '结束面试'; subtitle = '确认结束面试并生成报告？'; form = 'finish-form'
    body = `<form id="finish-form"><div class="finish-count"><strong>${state.interview?.answered || 0}</strong><span>次已提交回答</span></div><p class="dialog-description">报告包含综合评分、能力维度与改进建议，结束后可查看完整问答。</p>${state.draft ? '<p class="hint">当前未提交的草稿不会计入报告，可以返回继续作答。</p>' : ''}</form>`
    footer = '<button type="button" class="secondary" data-close>继续回答</button><button type="submit" form="finish-form">结束并生成报告</button>'
  } else return ''
  return `<dialog id="app-dialog" class="modal modal-${state.dialog} ${wide ? 'modal-wide' : ''}" aria-labelledby="dialog-title" aria-describedby="dialog-subtitle"><div class="dialog-header"><div><span class="eyebrow">ASKPATH WORKSPACE</span><h2 id="dialog-title">${title}</h2><p id="dialog-subtitle">${escapeHtml(subtitle)}</p></div><button type="button" class="icon-button" data-close aria-label="关闭弹窗">${icon('close')}</button></div><div class="dialog-body">${state.message ? noticeView(state) : ''}${body}</div><div class="dialog-footer ${state.pending ? 'is-waiting' : ''}">${state.pending ? `<div class="dialog-pending" role="status"><span class="spinner"></span><span>${escapeHtml(state.pending.label)}<small>已等待 <span data-wait-seconds>0</span> 秒</small></span></div>` : ''}${footer}</div></dialog>`
}

function reportView(report) {
  if (!report) return '<section class="card"><h2>报告暂未生成</h2></section>'
  const assessments = report.assessments || []
  const insufficient = [...(report.insufficientDimensions || [])]
  let promotedSingleAnswer = false
  const dimensions = (report.dimensions || []).map(dimension => {
    const storedCount = Number(dimension.answerCount)
    const answerCount = Number.isFinite(storedCount) && storedCount > 0 ? storedCount
      : assessments.filter(item => item.dimension === dimension.name).length
    if (answerCount === 1) {
      promotedSingleAnswer = true
      if (!insufficient.some(item => item.name === dimension.name)) {
        insufficient.push({
          name: dimension.name,
          answerCount,
          reason: '该方向目前只有1道已答题，不纳入能力维度分和综合分；至少需要两道回答综合判断。',
          evidence: assessments.filter(item => item.dimension === dimension.name).map(item => ({ answerIndex: item.answerIndex, quote: item.quote })),
        })
      }
      return null
    }
    return {
      ...dimension,
      answerCount,
    }
  }).filter(Boolean)
  const overallScore = promotedSingleAnswer
    ? dimensions.length ? Math.round(dimensions.reduce((sum, item) => sum + Number(item.score || 0), 0) / dimensions.length) : null
    : report.overallScore
  const scoreText = overallScore == null ? '—' : escapeHtml(overallScore)
  const scoreSuffix = overallScore == null ? '<small>证据不足</small>' : '<small> / 100</small>'
  const insufficientView = insufficient.length
    ? `<section class="insufficient-dimensions"><h3>证据不足的方向</h3>${insufficient.map(item => `<article><div class="dimension-label"><b>${escapeHtml(item.name)}</b><span>证据不足 · ${escapeHtml(item.answerCount ?? 1)} 题</span></div><p>${escapeHtml(item.reason || '至少需要两道回答综合判断。')}</p>${(item.evidence || []).map(evidence => `<blockquote>第 ${escapeHtml(evidence.answerIndex)} 题：${escapeHtml(evidence.quote)}</blockquote>`).join('')}</article>`).join('')}</section>`
    : ''
  const dimensionsView = dimensions.length
    ? `<div class="dimensions">${dimensions.map(d => `<div><div class="dimension-label"><b>${escapeHtml(d.name)}</b><span>本次表现 · ${escapeHtml(d.score)} / 100 · ${escapeHtml(d.answerCount)} 题</span></div><div class="bar"><i style="width:${Math.max(0, Math.min(100, Number(d.score) || 0))}%"></i></div><p>${escapeHtml(d.reason || '')}</p></div>`).join('')}</div>`
    : '<p class="no-score">至少需要同一方向的两道回答，才能形成能力维度分和综合评分。</p>'
  return `<section class="card report"><span class="eyebrow">INTERVIEW REPORT</span><div class="score"><span>综合评分</span><strong>${scoreText}${scoreSuffix}</strong></div><p>${escapeHtml(report.summary || '')}</p>${radarChart(dimensions)}${dimensionsView}${insufficientView}${assessmentsView(report.assessments)}<div class="report-notes"><section><h3>${icon('check')}表现亮点</h3><ul>${(report.strengths || []).map(item => `<li>${escapeHtml(item)}</li>`).join('')}</ul></section><section><h3>${icon('spark')}改进建议</h3><ul>${(report.improvements || []).map(item => `<li>${escapeHtml(item)}</li>`).join('')}</ul></section></div><p class="hint">同一方向至少需要两道回答才计入能力评分；证据不足的方向不计入综合分，未考察的能力不作推断。</p></section>`
}

// 逐题依据默认折叠，保留总分和维度图的阅读空间；旧报告没有该字段时仍可展示。
function assessmentsView(assessments) {
  if (!Array.isArray(assessments) || !assessments.length) return ''
  const verdicts = { CORRECT: '正确完整', PARTIAL: '部分正确', INCORRECT: '核心错误', UNKNOWN: '未答出', OFF_TOPIC: '偏离问题' }
  return `<details class="transcript assessment-list"><summary>逐题评价与依据<span>${assessments.length} 题</span>${icon('chevron')}</summary>${assessments.map(a => `<article><div class="dimension-label"><b>第 ${escapeHtml(a.answerIndex)} 题 · ${escapeHtml(a.dimension)}</b><span>${escapeHtml(verdicts[a.verdict] || a.verdict)} · ${escapeHtml(a.score)} / 100</span></div><p>${escapeHtml(a.question || '')}</p><blockquote>${escapeHtml(a.quote)}</blockquote><p>${escapeHtml(a.reason)}</p></article>`).join('')}</details>`
}

// 报告维度动态生成；少于三个维度时使用下方的分数条。
function radarChart(dimensions) {
  if (dimensions.length < 3) return ''
  const center = 150, radius = 100, count = dimensions.length
  const point = (index, ratio) => { const angle = 2 * Math.PI * index / count - Math.PI / 2; return [center + Math.cos(angle) * radius * ratio, center + Math.sin(angle) * radius * ratio] }
  const polygon = ratio => dimensions.map((_, index) => point(index, ratio).join(',')).join(' ')
  const scores = dimensions.map((dimension, index) => point(index, Math.max(0, Math.min(100, Number(dimension.score) || 0)) / 100).join(',')).join(' ')
  const axes = dimensions.map((_, index) => { const [x, y] = point(index, 1); return `<line x1="150" y1="150" x2="${x}" y2="${y}"/>` }).join('')
  const labels = dimensions.map((_, index) => { const [x, y] = point(index, 1.16); return `<text x="${x}" y="${y}" text-anchor="middle" dominant-baseline="middle">${index + 1}</text>` }).join('')
  return `<div class="radar-wrap"><div><h3>本次作答维度</h3><svg class="radar" viewBox="0 0 300 300" role="img" aria-label="本次作答表现维度图，具体分数见下方列表"><g class="radar-grid">${[.25, .5, .75, 1].map(ratio => `<polygon points="${polygon(ratio)}"/>`).join('')}${axes}</g><polygon class="radar-score" points="${scores}"/>${labels}</svg></div><ol class="radar-legend">${dimensions.map(dimension => { const count = Number(dimension.answerCount); return `<li>${escapeHtml(dimension.name)}<b>${escapeHtml(dimension.score)} / 100${Number.isFinite(count) && count > 0 ? ` · ${count} 题` : ''}</b></li>` }).join('')}</ol></div>`
}
