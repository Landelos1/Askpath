// 一次只跟踪一场报告；切换页面后丢弃旧响应，网络中断时自动继续查询。
export function createReportPoller({ load, update, error, interval = 2000, retryInterval = 5000 }) {
  let currentId = null, generation = 0, timer, request
  function stop() {
    currentId = null; generation++; clearTimeout(timer); request?.abort()
  }
  function watch(id) {
    if (currentId === id) return
    stop(); currentId = id
    const token = generation
    async function poll() {
      request = new AbortController()
      let delay = interval
      try {
        const interview = await load(id, request.signal)
        if (token !== generation) return
        error(''); update(interview)
        if (interview.status !== 'REPORT_GENERATING') { stop(); return }
      } catch {
        if (token !== generation) return
        error('暂时无法获取报告状态，正在自动重试。'); delay = retryInterval
      }
      if (token === generation) timer = setTimeout(poll, delay)
    }
    timer = setTimeout(poll, interval)
  }
  return { watch, stop }
}
