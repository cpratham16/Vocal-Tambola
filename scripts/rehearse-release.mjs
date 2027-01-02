import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { readFileSync, writeFileSync, unlinkSync } from 'node:fs'
import { withStack } from './isolated-stack.mjs'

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
await withStack(async ({compose, db, sql, call, eventually, marker}) => {
  const create = async () => JSON.parse((await call('/api/rooms',201,settings)).text)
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
  const vocabulary = readFileSync(new URL('../client/public/synonyms.tsv',import.meta.url),'utf8')
  await call('/api/rooms',400,{...settings,vocabulary:'missing fields'})
  const host = JSON.parse((await call('/api/rooms',201,{...settings,vocabulary})).text)
  const other = await create()
  await call('/api/rooms',503,settings)
  const path = '/api/rooms/' + host.roomCode
  const gamePath = '/api/game/' + host.roomCode
  await call(path,401)
  await call(gamePath+'/insights',401)
  await call(gamePath+'/insights',403,null,other.token)
  await call(gamePath+'/insights',409,null,host.token)
  await call(gamePath+'/results',401)
  await call(path,403,null,other.token)
  await call(gamePath+'/results',403,null,other.token)
  await call(gamePath+'/results',409,null,host.token)
  await call(path+'/join',400,{displayName:' '})
  const members = [host]
  for (let i=1; i<40; i++) {
    members.push(JSON.parse((await call(path+'/join',200,{displayName:'Player'+i})).text))
  }
  await call(path+'/join',409,{displayName:'Extra'})
  await call(path+'/start',403,{},members[1].token)
  const lobby = await call(path,200,null,members[1].token)
  assert.equal(JSON.parse(lobby.text).status,'LOBBY')
  assert.equal(JSON.parse(lobby.text).customVocabulary,true)
  assert.doesNotMatch(lobby.text,/swift|rapid|Moving quickly|customBank/)
  await call(gamePath+'/insights',403,null,members[1].token)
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
  assert.equal(opening.grid.flat().length,20)
  assert.ok(!('questions' in opening || 'scores' in opening || 'attempts' in opening))
  await call(path+'/start',409,{},host.token)
  await call(path+'/join',409,{displayName:'Late'})
  await call(gamePath+'/state',403,null,other.token)
  await call(gamePath+'/results',409,null,members[1].token)
  console.log('Verified HTTPS membership, host-only start, input validation and pre-game privacy')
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
  const privateState = JSON.parse((await call(gamePath+'/state',200,null,members[1].token)).text)
  assert.equal(privateState.myCell,0)
  assert.deepEqual(privateState.currentQuestion,{clueType:'SYNONYM',clueWord:'rapid'})
  assert.ok(privateState.grid.flat().includes('swift'))
  assert.ok(!('answer' in privateState.currentQuestion))
  assert.ok(!('attempts' in privateState || 'scores' in privateState || 'questions' in privateState))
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
  assert.equal(room.customVocabulary,true)
  assert.equal(sql("select count(*) from game_sessions where phase='ABORTED'"),'1')
  unlinkSync(marker)
  db('pg_dump','-U','bootstrap','-Fc','-d','wordbingo','-f','/tmp/drill.dump')
  db('createdb','-U','bootstrap','drill')
  db('pg_restore','-U','bootstrap','--exit-on-error','-d','drill','/tmp/drill.dump')
  for (const table of ['players','rooms','game_sessions','player_responses','flyway_schema_history']) {
    const query = 'select count(*) from '+table
    assert.equal(sql(query,'drill'),sql(query))
  }
  const bankCount = "select count(*) from rooms where custom_bank is not null and custom_bank::jsonb->'questions'->0->>'answer'='swift'"
  assert.equal(sql(bankCount,'drill'),'1')
  console.log('Verified custom lesson validation, access, interruption and restore')
  console.log('Verified admission limits, drain, interruption recovery and PostgreSQL restore')
  sql("update rooms set status='EXPIRED', expires_at=now()-interval '23 hours'")
  sql("update rooms set expires_at=now()-interval '25 hours' where custom_bank is not null")
  await eventually(function purge() { return sql('select count(*) from rooms') === '1' })
  assert.equal(sql("select count(*) from rooms where expires_at > now()-interval '24 hours'"),'1')
  assert.equal(sql('select count(*) from rooms where custom_bank is not null'),'0')
  assert.equal(sql('select count(*) from game_sessions'),'0')
  await call(gamePath+'/insights',403,null,host.token)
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
})
