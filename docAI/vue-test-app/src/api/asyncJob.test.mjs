import test from 'node:test'
import assert from 'node:assert/strict'
import { createAsyncJobRunner } from './asyncJob.js'

test('runAsyncJob submits once and polls until success', async () => {
  const calls = []
  const runner = createAsyncJobRunner({
    submit: async () => {
      calls.push('submit')
      return { data: { jobId: 'job-1' } }
    },
    getJob: async (jobId) => {
      calls.push(`poll:${jobId}`)
      return calls.filter((item) => item.startsWith('poll')).length === 1
        ? { data: { jobId, status: 'running' } }
        : { data: { jobId, status: 'success', result: { answer: 'done' } } }
    },
    delay: async () => {}
  })

  const result = await runner.runAsyncJob()

  assert.deepEqual(calls, ['submit', 'poll:job-1', 'poll:job-1'])
  assert.deepEqual(result, { answer: 'done' })
})

test('runAsyncJob throws failed job error', async () => {
  const runner = createAsyncJobRunner({
    submit: async () => ({ data: { jobId: 'job-2' } }),
    getJob: async () => ({ data: { status: 'failed', error: 'model unavailable' } }),
    delay: async () => {}
  })

  await assert.rejects(() => runner.runAsyncJob(), /model unavailable/)
})

test('agent stream is awaited before the authoritative result is read', async () => {
  const calls = []
  const runner = createAsyncJobRunner({
    submit: async () => ({ data: { jobId: 'agent-1' } }),
    subscribe: async id => { calls.push(`stream:${id}`) },
    getJob: async id => {
      calls.push(`result:${id}`)
      return { data: { status: 'success', result: { status: 'action_required' } } }
    }
  })
  assert.deepEqual(await runner.runAsyncJob(), { status: 'action_required' })
  assert.deepEqual(calls, ['stream:agent-1', 'result:agent-1'])
})

test('broken agent event transport is surfaced without repeating the write submission', async () => {
  let submitted = 0
  const runner = createAsyncJobRunner({
    submit: async () => { submitted++; return { jobId: 'agent-2' } },
    subscribe: async () => { throw new Error('event connection lost') },
    getJob: async () => ({ status: 'success', result: {} })
  })
  await assert.rejects(runner.runAsyncJob(), /event connection lost/)
  assert.equal(submitted, 1)
})
