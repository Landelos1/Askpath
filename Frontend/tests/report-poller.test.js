import test from 'node:test'
import assert from 'node:assert/strict'
import { setImmediate } from 'node:timers/promises'
import { createReportPoller } from '../src/report-poller.js'

// 使用虚拟计时验证轮询生命周期，不依赖真实后端或等待真实秒数。
test('同一报告只启动一个轮询，完成后停止', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let calls = 0
  const updates = []
  const poller = createReportPoller({
    load: async id => ({ id, status: ++calls === 1 ? 'REPORT_GENERATING' : 'FINISHED' }),
    update: value => updates.push(value), error: () => {},
  })
  t.after(poller.stop)
  poller.watch(1); poller.watch(1)
  t.mock.timers.tick(2000); await setImmediate()
  assert.equal(calls, 1)
  t.mock.timers.tick(2000); await setImmediate()
  assert.equal(updates.at(-1).status, 'FINISHED')
  t.mock.timers.tick(20000); await setImmediate()
  assert.equal(calls, 2)
})

test('切换面试会取消旧请求，旧响应不能覆盖当前报告', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let resolveOld, oldSignal
  const updates = []
  const poller = createReportPoller({
    load: (id, signal) => id === 1 ? new Promise(resolve => { resolveOld = resolve; oldSignal = signal }) : Promise.resolve({ id, status: 'FINISHED' }),
    update: value => updates.push(value), error: () => {},
  })
  t.after(poller.stop)
  poller.watch(1); t.mock.timers.tick(2000)
  poller.watch(2)
  assert.equal(oldSignal.aborted, true)
  resolveOld({ id: 1, status: 'FINISHED' }); await setImmediate()
  assert.deepEqual(updates, [])
  t.mock.timers.tick(2000); await setImmediate()
  assert.deepEqual(updates.map(value => value.id), [2])
})

test('网络失败自动重试，离开页面后停止查询', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let calls = 0
  const errors = []
  const poller = createReportPoller({
    load: async id => { if (++calls === 1) throw new Error('offline'); return { id, status: 'REPORT_GENERATING' } },
    update: () => {}, error: value => errors.push(value),
  })
  t.after(poller.stop)
  poller.watch(1); t.mock.timers.tick(2000); await setImmediate()
  assert.ok(errors[0].includes('自动重试'))
  t.mock.timers.tick(5000); await setImmediate()
  assert.equal(calls, 2)
  assert.equal(errors.at(-1), '')
  poller.stop(); t.mock.timers.tick(20000); await setImmediate()
  assert.equal(calls, 2)
})
