// Runs only against a fresh Compose project and loopback ports. Never target a real installation.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { setDefaultCACertificates } from 'node:tls'
import { randomBytes, randomUUID } from 'node:crypto'
import { mkdtempSync, mkdirSync, writeFileSync, unlinkSync, rmdirSync } from 'node:fs'
import { request } from 'node:https'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'

const project = 'wbcheck-' + randomBytes(6).toString('hex')
const dir = mkdtempSync(join(tmpdir(), project))
const control = join(dir, 'control')
const marker = join(control, 'drain')
const keys = ['DB_ADMIN_PASS','DB_PASS','JWT_SECRET'].map(name => join(dir, name))
const env = {
  ...process.env, COMPOSE_DISABLE_ENV_FILE: '1', SITE_DOMAIN: 'localhost',
  RUNTIME_DIR: dir.replaceAll('\\','/'), RELEASE_ID: project,
  HTTP_BIND: '127.0.0.1:18080', HTTPS_BIND: '127.0.0.1:18443', MAX_ROOMS: '2', MAX_SOCKETS: '100'
}
function compose(...args) {
  return execFileSync('docker',['compose','-p',project,'-f','compose.production.yml',...args],
    { env, encoding:'utf8', stdio:['ignore','pipe','inherit'] }).trim()
}
const db = (...args) => compose('exec','-T','db', ...args)
const sql = (query, target = 'wordbingo') =>
  db('psql','-U','bootstrap','-d',target,'-v','ON_ERROR_STOP=1','-Atc',query)
let ca
function call(path, expected = 200, body, token) {
  const headers = { Host: 'localhost', Origin: 'https://localhost' }
  if (body) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = 'Bearer ' + token
  return new Promise((resolve,reject) => {
    const req = request({ hostname:'127.0.0.1', port:18443, servername:'localhost', ca,
      path, method:body ? 'POST' : 'GET', headers, timeout:12000 }, res => {
      let text = ''
      res.on('data', part => { text += part })
      res.on('end', () => {
        if (res.statusCode !== expected) return reject(new Error(path + ' returned ' + res.statusCode + ', expected ' + expected))
        resolve({ text, headers:res.headers })
      })
    })
    req.on('error',reject)
    req.on('timeout', () => req.destroy(new Error('HTTPS timeout')))
    req.end(body ? JSON.stringify(body) : undefined)
  })
}
async function eventually(check, attempts = 90) {
  for (let i = 0; i < attempts; i++) {
    if (await check()) return
    await sleep(1000)
  }
  throw new Error('Timed out waiting for ' + check.name)
}
// Exercise the raw STOMP endpoint behind the same TLS proxy used by SockJS.
function connect(member, code) {
  const socket = new WebSocket('wss://localhost:18443/ws/websocket')
  const client = { socket, commandId:randomUUID() }
  const send = frame => socket.send(frame + '\0')
  socket.onopen = () => send('CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer '+member.token+'\n\n')
  socket.onmessage = ({data}) => {
    for (const frame of data.split('\0')) {
      if (frame.startsWith('CONNECTED')) {
        send('SUBSCRIBE\nid:game\ndestination:/topic/game/'+code+'\n\n')
        send('SUBSCRIBE\nid:receipt\ndestination:/user/queue/receipts\n\n')
        client.connected = true
      } else if (frame.startsWith('MESSAGE')) {
        const event = JSON.parse(frame.slice(frame.indexOf('\n\n')+2))
        if (event.event === 'ROUND_ACTIVE' && !client.opened) {
          client.opened = Date.now()
          send('SEND\ndestination:/app/game/'+code+'/answer\ncontent-type:application/json\n\n'+
            JSON.stringify({sessionId:event.sessionId,round:1,cellIndex:0,commandId:client.commandId}))
        } else if (event.commandId === client.commandId && event.accepted) {
          client.confirmed = Date.now()
        }
      } else if (frame.startsWith('ERROR')) client.failed = true
    }
  }
  socket.onerror = () => { client.failed = true }
  socket.onclose = () => { client.failed = true }
  return client
}

function report(label, times) {
  times.sort((a,b) => a-b)
  console.log(label, 'in ms (p50 / p95 / p99 / max)',times[19],times[37],times[39],times[39])
}

const settings = {hostDisplayName:'Teacher',difficulty:'HARD',questionCount:10,questionType:'SYNONYM',maxPlayers:40,timePerQuestion:10}
const create = async () => JSON.parse((await call('/api/rooms',201,settings)).text)
const imageNames = ['web','backend'].map(name => 'wordbingo-' + name + ':' + project)
try {
  mkdirSync(control)
  for (const key of keys) writeFileSync(key,randomBytes(48).toString('hex'),{mode:0o444,flag:'wx'})
  compose('config','-q')
  compose('up','--build','--wait','--wait-timeout','180')
  ca = compose('exec','-T','web','cat','/data/caddy/pki/authorities/local/root.crt')
  const home = await call('/room/ABCDEF/lobby')
  assert.match(home.text, /id="root"/)
  assert.match(home.headers['strict-transport-security'], /max-age=/)
  assert.match(home.headers['content-security-policy'], /frame-ancestors 'none'/)
  assert.equal(JSON.parse((await call('/health')).text).status,'ready')
  await call('/live')
  await call('/actuator/prometheus',404)
  await call('/.env',404)
  await call('/.git/config',404)
  assert.equal(JSON.parse((await call('/ws/info')).text).websocket,true)
  assert.equal(sql("select rolsuper from pg_roles where rolname='wordbingo'"),'f')
  const metrics = compose('exec','-T','app','wget','-qO-','http://127.0.0.1:9090/actuator/prometheus')
  assert.ok(metrics.includes('game_rooms_active'))
  console.log('Verified trusted local TLS, SPA, headers, health, socket discovery, private metrics and DB role')
  const host = await create()
  const other = await create()
  await call('/api/rooms',503,settings)
  const path = '/api/rooms/' + host.roomCode
  const members = [host]
  for (let i=1; i<40; i++) {
    members.push(JSON.parse((await call(path+'/join',200,{displayName:'Player'+i})).text))
  }
  await call(path+'/join',409,{displayName:'Extra'})
  setDefaultCACertificates([ca])
  const clients = members.map(member => connect(member,host.roomCode))
  await eventually(function connected() {
    assert.ok(!clients.some(c => c.failed),'WSS connection failed')
    return clients.every(c => c.connected)
  },12)
  await call(path+'/start',202,{},host.token)
  await eventually(async function active() {
    return JSON.parse((await call(path,200,null,host.token)).text).status === 'ACTIVE'
  })
  const opening = JSON.parse((await call('/api/game/'+host.roomCode+'/state',200,null,host.token)).text)
  assert.equal(opening.phase,'COUNTDOWN')
  const times = await Promise.all(members.map(async member => {
    const started = performance.now()
    const state = JSON.parse((await call('/api/game/'+host.roomCode+'/state',200,null,member.token)).text)
    assert.ok(state.sessionId)
    return Math.round(performance.now()-started)
  }))
  report('40 parallel state reads over TLS',times)
  await eventually(function answered() {
    assert.ok(!clients.some(c => c.failed),'Unexpected WebSocket disconnect')
    return clients.every(c => c.confirmed)
  },15)
  report('40 WSS round events from countdown deadline',clients.map(c => c.opened-opening.deadline))
  report('40 WSS answer acknowledgements',clients.map(c => c.confirmed-c.opened))
  assert.equal(sql('select count(*) from player_responses'),'40')
  assert.equal(sql('select count(distinct player_id) from player_responses'),'40')
  clients.forEach(c => c.socket.close())
  writeFileSync(marker,'')
  assert.equal(JSON.parse((await call('/health')).text).status,'draining')
  await call('/api/rooms/'+other.roomCode+'/join',503,{displayName:'Late'})
  await call(path,200,null,host.token)
  compose('kill','-s','SIGKILL','app')
  compose('up','-d','--no-build','--wait','--wait-timeout','120','app')
  const room = JSON.parse((await call(path,200,null,host.token)).text)
  assert.equal(room.status,'LOBBY')
  assert.equal(room.failure,'INTERRUPTED')
  assert.equal(sql("select count(*) from game_sessions where phase='ABORTED'"),'1')
  unlinkSync(marker)
  db('pg_dump','-U','bootstrap','-Fc','-d','wordbingo','-f','/tmp/drill.dump')
  db('createdb','-U','bootstrap','drill')
  db('pg_restore','-U','bootstrap','--exit-on-error','-d','drill','/tmp/drill.dump')
  for (const table of ['players','rooms','game_sessions','player_responses','flyway_schema_history']) {
    const query = 'select count(*) from '+table
    assert.equal(sql(query,'drill'),sql(query))
  }
  console.log('Verified admission limits, drain, interruption recovery and PostgreSQL restore')
  sql("update rooms set status='EXPIRED', expires_at=now()-interval '23 hours'")
  sql("update rooms set expires_at=now()-interval '25 hours' where id=(select id from rooms limit 1)")
  await eventually(function purge() { return sql('select count(*) from rooms') === '1' })
  assert.equal(sql("select count(*) from rooms where expires_at > now()-interval '24 hours'"),'1')
  console.log('Verified scheduled 24-hour retention in production configuration')
  // Restart only this synthetic database. The lost advisory lock must force a fresh owner.
  const appId = compose('ps','-q','app')
  const startedAt = () => execFileSync('docker',['inspect','--format','{{.State.StartedAt}}',appId],{encoding:'utf8'})
  const original = startedAt()
  compose('restart','db')
  await eventually(async function recovered() {
    if (startedAt() === original) return false
    try {
      return JSON.parse((await call('/health')).text).status === 'ready'
    } catch { return false }
  },120)
  assert.equal(sql("select count(*) from pg_locks where locktype='advisory' and objid=78264011 and granted"),'1')
  console.log('Verified service restart and single ownership after database interruption')
} catch (error) {
  try {
    const log = compose('logs','--tail','150','app','db','web')
    for (const line of log.split('\n').filter(line => /Caused by:|ERROR|FATAL|Error:/.test(line)).slice(-8)) {
      if (!/secret|password|jwt|token|bearer/i.test(line)) console.error(line.slice(0,220))
    }
  } catch { /* Preserve the original error. */ }
  throw error
} finally {
  compose('down','--volumes','--remove-orphans')
  for (const name of imageNames) {
    try { execFileSync('docker',['image','rm',name],{stdio:'ignore'}) } catch { /* Build may have failed. */ }
  }
  for (const file of [...keys,marker]) {
    try { unlinkSync(file) } catch (error) { if (error.code !== 'ENOENT') throw error }
  }
  rmdirSync(control)
  rmdirSync(dir)
}
