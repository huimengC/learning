import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveAgentInteraction } from './agentInteraction.js'

// RuoYi-Vue3 modal confirm/prompt and the real Python frozen-run continuation contract.
test('missing input is followed by a separate approval of frozen arguments', async () => {
    const calls = []
    const api = {
        resumeWithInput: async (id, input) => {
            calls.push(['input', id, input])
            return { data: { runId: id, status: 'action_required', approval: { token: 'bound-token', tool: 'file.delete', arguments: { documentId: 'owned-document' } } } }
        },
        confirmApproval: async (id, token) => {
            calls.push(['approve', id, token])
            return { data: { runId: id, status: 'success', answer: 'verified result' } }
        }
    }
    const dialogs = {
        prompt: async () => ({ value: '{"documentId":"owned-document"}' }),
        confirm: async (message) => { assert.match(message, /owned-document/); return 'confirm' }
    }
    const result = await resolveAgentInteraction({ runId: 'run-1', status: 'input_required', inputRequest: { tool: 'file.delete', question: 'documentId required' } }, api, dialogs)
    assert.equal(result.status, 'success')
    assert.deepEqual(calls, [['input', 'run-1', { documentId: 'owned-document' }], ['approve', 'run-1', 'bound-token']])
})

test('declining confirmation cancels the original run without executing approval', async () => {
    const cancelled = []
    const result = await resolveAgentInteraction({ runId: 'run-2', status: 'action_required', approval: { tool: 'delete', arguments: {}, token: 'token' } }, {
        cancelTask: async (id) => { cancelled.push(id); return { data: { status: 'cancelled', runId: id } } }
    }, { confirm: async () => { throw 'cancel' } })
    assert.deepEqual(cancelled, ['run-2'])
    assert.equal(result.status, 'cancelled')
})

test('failed runs never become a fabricated successful reply', async () => {
    await assert.rejects(() => resolveAgentInteraction({ status: 'failed', error: 'provider unavailable' }, {}, {}), /provider unavailable/)
})
