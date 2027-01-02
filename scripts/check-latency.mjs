// Apply the release target to one completed raw benchmark log. Reject partial
// output, including a fast first round followed by a failed game.
import { appendFileSync, readFileSync } from 'node:fs'
import assert from 'node:assert/strict'

const [file, ...options] = process.argv.slice(2)
const strict = options.includes('--all-samples')
const requireReports = options.includes('--classrooms')
assert.ok(file && options.every(option => ['--classrooms','--all-samples'].includes(option)),
  'Usage: node scripts/check-latency.mjs <log> [--all-samples] [--classrooms]')
const log = readFileSync(file,'utf8')
const reports = [...log.matchAll(/^Report (.+)$/gm)]
const direct = [...log.matchAll(/^(?:Direct Spring HTTP and WebSocket|Caddy HTTPS and WSS) run (\d+) rooms x (\d+) players\s*$/gm)]
assert.equal(reports.length + direct.length,1,'Expected exactly one benchmark')
let ms, clients
const phases = {}
if (reports.length) {
  const report = JSON.parse(reports[0][1])
  clients = report.rooms * report.players
  assert.ok(/^PASS\s*$/m.test(log) && report.peakRooms === report.rooms &&
    report.counts.errors === 0 && report.counts.discrepancies === 0 && report.counts.finished === clients &&
    report.counts.sockets === clients && report.counts.events === clients*20 && report.counts.receipts === clients*10 &&
    report.outstandingEvents === 0 && report.outstandingReceipts === 0, 'Incomplete HTTPS run')
  ms = report.ms
} else {
  clients = Number(direct[0][1]) * Number(direct[0][2])
  if (direct[0][0].startsWith('Caddy')) {
    const proof = log.match(/^Verified HTTPS requests=(\d+) WSS sockets=(\d+)(?: reports=(\d+))?\s*$/m)
    const rooms = Number(direct[0][1])
    const last = [...log.matchAll(/^clients=(\d+) starts=(\d+) peakRooms=(\d+) events=(\d+) receipts=(\d+) presence=(\d+) reviews=(\d+)\s*$/gm)].at(-1)
    assert.ok(last && +last[1] === clients && +last[2] === rooms && +last[3] === rooms &&
      +last[4] === clients*20 && +last[5] === clients*10 && +last[7] === clients, 'Incomplete game counters')
    const presence = +last[6]
    const dashboards = Number(proof?.[3] ?? 0)
    if (proof?.[3] !== undefined) {
      assert.equal(dashboards,rooms,'Expected one report per host')
      phases.insights = rooms
    }
    assert.ok(proof && Number(proof[1]) === 2*clients + rooms + presence + dashboards &&
      Number(proof[2]) === clients, 'Missing verified TLS clients')
    Object.assign(phases, {create:rooms, join:clients-rooms, handshake:clients, presence})
  }
  assert.ok(/^PASS: database counts verified\s*$/m.test(log),'Incomplete backend run')
  ms = {}
  for (const match of log.matchAll(/^(\w+) n=(\d+) p50=(-?\d+) p95=(-?\d+) p99=(-?\d+) max=(-?\d+) ms\s*$/gm)) {
    const [,key,n,p50,p95,p99,max] = match
    assert.ok(!Object.hasOwn(ms,key),'Duplicate series '+key)
    ms[key] = {n:+n,p50:+p50,p95:+p95,p99:+p99,max:+max}
  }
}
if (requireReports) assert.ok(phases.insights > 0,'Missing HTTPS classroom reports')
const metric = strict ? 'max' : 'p99'
for (const key of ['start','scheduler','signal','clue','receipt','results']) {
  phases[key] = clients * (key === 'start' || key === 'results' ? 1 : 10)
}
const summary = [
  '### '+clients+' players · '+metric+' below 200 ms',
  '',
  '| Operation | Samples | p50 | p95 | p99 | Max | Target |',
  '|---|---:|---:|---:|---:|---:|---|'
]
for (const [key,expected] of Object.entries(phases)) {
  const value = ms[key]?.[metric]
  const {n,p50,p95,p99,max} = ms[key] ?? {}
  assert.ok(expected > 0 && n === expected && [p50,p95,p99,max].every(Number.isSafeInteger) &&
      0 <= p50 && p50 <= p95 && p95 <= p99 && p99 <= max,
    'Missing samples or invalid timing for '+key)
  summary.push('| '+[key,n,p50,p95,p99,max,value < 200 ? 'Pass' : 'Miss'].join(' | ')+' |')
  console.log(key,metric,value,'ms')
  if (value >= 200) process.exitCode = 1
}
if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY,summary.join('\n')+'\n')
if (process.exitCode) console.error('Latency target missed. Each '+metric+' must be below 200 ms.')
