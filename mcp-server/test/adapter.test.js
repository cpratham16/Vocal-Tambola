import { createApp } from '../src/index.js'
import { once } from 'node:events'
import { randomUUID } from 'node:crypto'
import { test } from 'node:test'
import assert from 'node:assert/strict'

const input = { difficulty: 'HARD', question_count: 10, question_types: ['SYNONYM'], grid_size: 20 }
const token = randomUUID()
const badProvider = { chat: { completions: { create: async () => ({ choices: [{ message: { content: 'invalid' } }] }) } } }

for (const [name, provider, auth, body, status] of [
    ['offline', null, token, input, 503],
    ['unauthorized', badProvider, '', input, 401],
    ['invalid count', badProvider, token, { ...input, question_count: 0 }, 400],
    ['malformed response', badProvider, token, input, 502],
]) test(name, async t => {
    const server = createApp({ provider, token }).listen(0, '127.0.0.1')
    t.after(() => server.close())
    await once(server, 'listening')
    const result = await fetch(`http://127.0.0.1:${server.address().port}/call`, {
        method: 'POST', headers: { 'content-type': 'application/json', authorization: 'Bearer ' + auth },
        body: JSON.stringify({ tool: 'generate_word_bank', input: body }),
    })
    assert.equal(result.status, status)
})
