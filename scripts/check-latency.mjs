// Apply the release target to one completed raw benchmark log. Reject partial
// output, including a fast first round followed by a failed game.
import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'

const [file, strict] = process.argv.slice(2)
assert.ok(file && (!strict || strict === '--all-samples'),
  'Usage: node scripts/check-latency.mjs <log> [--all-samples]')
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
    !report.counts.errors && !report.counts.discrepancies && report.counts.finished === clients &&
    report.outstandingEvents === 0 && report.outstandingReceipts === 0, 'Incomplete HTTPS run')
  ms = report.ms
} else {
  clients = Number(direct[0][1]) * Number(direct[0][2])
  if (direct[0][0].startsWith('Caddy')) {
    const proof = log.match(/^Verified HTTPS requests=(\d+) WSS sockets=(\d+)\s*$/m)
    const rooms = Number(direct[0][1])
    const last = [...log.matchAll(/^clients=(\d+) starts=(\d+) peakRooms=(\d+) events=(\d+) receipts=(\d+) presence=(\d+) reviews=(\d+)\s*$/gm)].at(-1)
    assert.ok(last && +last[1] === clients && +last[2] === rooms && +last[3] === rooms &&
      +last[4] === clients*20 && +last[5] === clients*10 && +last[7] === clients, 'Incomplete game counters')
    const presence = +last[6]
    assert.ok(proof && Number(proof[1]) === 2*clients + rooms + presence &&
      Number(proof[2]) === clients, 'Missing verified TLS clients')
    Object.assign(phases, {create:rooms, join:clients-rooms, handshake:clients, presence})
  }
  assert.ok(/^PASS: database counts verified\s*$/m.test(log),'Incomplete backend run')
  ms = {}
  for (const match of log.matchAll(/^(\w+) n=(\d+) p50=-?\d+ p95=-?\d+ p99=(-?\d+) max=(-?\d+) ms\s*$/gm)) {
    ms[match[1]] = {n:Number(match[2]),p99:Number(match[3]),max:Number(match[4])}
  }
}
const metric = strict ? 'max' : 'p99'
for (const key of ['start','scheduler','signal','clue','receipt','results']) {
  phases[key] = clients * (key === 'start' || key === 'results' ? 1 : 10)
}
for (const [key,expected] of Object.entries(phases)) {
  const value = ms[key]?.[metric]
  assert.ok(expected > 0 && ms[key]?.n === expected && Number.isFinite(value) && value >= 0 && ms[key].max >= ms[key].p99,
    'Missing samples or invalid timing for '+key)
  console.log(key,metric,value,'ms')
  if (value >= 200) process.exitCode = 1
}
if (process.exitCode) console.error('Latency target missed. Each '+metric+' must be below 200 ms.')
