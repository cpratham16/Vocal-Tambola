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
    const run = spawnSync(process.execPath,[fileURLToPath(new URL('./check-latency.mjs',import.meta.url)),file,...args], {
      env:{...process.env,GITHUB_STEP_SUMMARY:''}
    })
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
    valid.replace('presence n=120','presence n=119'), valid.replace('peakRooms=1','peakRooms=0'),
    valid.replace('p50=5','p50=9'),valid+'\nstart n=20 p50=1 p95=2 p99=3 max=4 ms']) {
    assert.equal(check(broken),1)
  }
})

test('reconciles the smaller classroom report with each measured series', () => {
  const counts = {errors:0, discrepancies:0, sockets:20, finished:20, receipts:200, events:400}
  const ms = Object.fromEntries(Object.entries(rows).slice(0,6)
    .map(([key,n]) => [key,{n,p50:1,p95:2,p99:3,max:4}]))
  const report = overrides => 'PASS\nReport '+JSON.stringify({
    rooms:1,players:20,peakRooms:1,counts:{...counts,...overrides},
    outstandingEvents:0,outstandingReceipts:0,ms
  })
  assert.equal(check(report({})),0)
  for (const broken of [{receipts:199},{events:399},{sockets:19},{discrepancies:1}]) {
    assert.equal(check(report(broken)),1)
  }
})

test('checks the count, latency and TLS request proof for every classroom dashboard', () => {
  const report = valid.replace('requests=161 WSS sockets=20','requests=162 WSS sockets=20 reports=1')
  const dashboards = report+'\ninsights n=1 p50=12 p95=12 p99=12 max=12 ms'
  assert.equal(check(dashboards,'--classrooms'),0)
  for (const missing of [valid,report,dashboards.replace('reports=1','reports=0'),
    dashboards.replace('requests=162','requests=161'),dashboards.replace('insights n=1','insights n=2'),
    dashboards.replace('p99=12 max=12','p99=200 max=200')]) {
    assert.equal(check(missing,'--classrooms'),1)
  }
})
