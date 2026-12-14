import test from 'node:test'
import assert from 'node:assert/strict'
import { workspaceView } from '../src/views.js'

function state(interview) {
  return { interview, jobs: [{ id: 1, name: 'Java 后端开发' }], resumes: [{ id: 1, fileName: '简历.pdf' }], busy: false, draft: '', pending: null }
}

test('面试方向不展示，进度可见，历史与当前问题位于回答框之前', () => {
  const html = workspaceView(state({
    id: 7, jobId: 1, resumeId: 1, status: 'IN_PROGRESS', answered: 1, targetAnswers: 24,
    topics: [{ name: '内部 Kafka 方向', status: 'DISCUSSED' }],
    messages: [
      { role: 'INTERVIEWER', content: '请先介绍一下。' },
      { role: 'USER', content: '我做过一个购票项目。' },
      { role: 'INTERVIEWER', content: '你提到了购票项目，消息投递失败时怎么处理？' },
    ],
  }))

  assert.match(html, /role="progressbar"/)
  assert.match(html, /已完成 1 \/ 24 次建议交流/)
  assert.doesNotMatch(html, /考察方向|内部 Kafka 方向|待讨论|已讨论/)
  assert.ok(html.indexOf('我做过一个购票项目。') < html.indexOf('你提到了购票项目'))
  assert.ok(html.indexOf('你提到了购票项目') < html.indexOf('id="answer"'))
  assert.match(html, /class="conversation-scroll"/)
  assert.doesNotMatch(html, /<details class="card transcript"/)
})

test('单题错误只显示证据不足，不进入能力维度分和综合评分', () => {
  const html = workspaceView(state({
    id: 8, jobId: 1, resumeId: 1, status: 'FINISHED', answered: 1, messages: [],
    report: {
      overallScore: null,
      summary: '本次评价1道已答题，但没有方向达到两道回答，未形成能力评分。',
      dimensions: [],
      insufficientDimensions: [{ name: 'Kafka 消息与分区', answerCount: 1, reason: '该方向目前只有1道已答题，不纳入能力维度分和综合分；至少需要两道回答综合判断。' }],
      assessments: [{ answerIndex: 1, dimension: 'Kafka 消息与分区', verdict: 'INCORRECT', score: 0, question: 'Kafka key 有什么作用？', quote: '不清楚', reason: '没有说明分区作用。' }],
      strengths: [], improvements: [],
    },
  }))

  assert.match(html, /综合评分<\/span><strong>—<small>证据不足/)
  assert.match(html, /证据不足 · 1 题/)
  assert.match(html, /不纳入能力维度分和综合分/)
  assert.doesNotMatch(html, /本次表现 · 0 \/ 100/)
  assert.doesNotMatch(html, /本次作答维度/)
})

test('兼容旧报告时也会将只有一道回答的维度降为证据不足', () => {
  const html = workspaceView(state({
    id: 9, jobId: 1, resumeId: 1, status: 'FINISHED', answered: 1, messages: [],
    report: {
      overallScore: 0,
      summary: '旧版单题报告',
      dimensions: [{ name: 'Kafka 消息与分区', score: 0, reason: '单题。' }],
      assessments: [{ answerIndex: 1, dimension: 'Kafka 消息与分区', verdict: 'INCORRECT', score: 0, question: 'Kafka key 有什么作用？', quote: '不清楚', reason: '没有说明分区作用。' }],
      strengths: [], improvements: [],
    },
  }))

  assert.match(html, /综合评分<\/span><strong>—<small>证据不足/)
  assert.match(html, /证据不足 · 1 题/)
  assert.doesNotMatch(html, /本次表现 · 0 \/ 100/)
})
