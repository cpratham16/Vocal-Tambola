import { test } from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, writeFileSync, unlinkSync, rmdirSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

const rows = {start:20, scheduler:200, signal:200, clue:200, receipt:200, results:20,
  create:1, join:19, handshake:20, presence:120}
const valid = [
  'Caddy HTTPS and WSS run 1 rooms x 20 players',
  'clients=20 starts=1 peakRooms=1 events=400 receipts=200 presence=120 reviews=20',
  'Verified HTTPS requests=161 WSS sockets=20',
  ...Object.entries(rows).map(([name,n]) => name+' n='+n+' p50=5 p95=7 p99=199 max=201 ms'),
  'PASS: database counts verified',
].join('\n')

function check(text, ...args) {
  const dir = mkdtempSync(join(tmpdir(),'latency-test-'))
  const file = join(dir,'benchmark.log')
  try {
    writeFileSync(file,text)
    const run = spawnSync(process.execPath,[fileURLToPath(new URL('./check-latency.mjs',import.meta.url)),file,...args])
    if (run.error) throw run.error
    return run.status
  } finally {
    unlinkSync(file)
    rmdirSync(dir)
  }
}

test('accepts a complete p99 pass, flags slower maxima and the exact 200 ms boundary', () => {
  assert.equal(check(valid),0)
  assert.equal(check(valid,'--all-samples'),1)
  for (const key of Object.keys(rows)) {
    const slow = valid.replace(new RegExp('^'+key+' (.+)p99=199','m'),key+' $1p99=200')
    assert.equal(check(slow),1,key)
  }
})

test('rejects partial, mixed, unverified or inconsistent high-density results', () => {
  for (const broken of [valid.split('PASS:')[0], valid+'\n'+valid, valid.replace('WSS sockets=20','WSS sockets=0'),
    valid.replace('requests=161','requests=41'), valid.replace('events=400','events=399'),
    valid.replace('presence n=120','presence n=119'), valid.replace('peakRooms=1','peakRooms=0')]) {
    assert.equal(check(broken),1)
  }
})
