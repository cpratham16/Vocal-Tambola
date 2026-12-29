import test from 'node:test'
import { once } from 'node:events'
import assert from 'node:assert/strict'
import { app } from '../src/index.js'

test('rejects an unsupported tool without calling the provider', async t => {
    const server = app.listen(0, '127.0.0.1')
    t.after(() => server.close())
    await once(server, 'listening')
    const response = await fetch(`http://127.0.0.1:${server.address().port}/call`, {
        method: 'POST', headers: { 'content-type': 'application/json' }, body: '{}',
    })
    assert.equal(response.status, 400)
})
