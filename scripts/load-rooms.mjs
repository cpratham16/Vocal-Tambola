// Synthetic players, always in a new loopback-only release stack. No external target option.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { randomUUID } from 'node:crypto'
import { execFile } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'
import { withStack } from './isolated-stack.mjs'

const rooms = Number(process.argv[2])
const players = Number(process.argv[3])
const spread = Number(process.argv[4] ?? 3000)
assert.ok(Number.isInteger(rooms) && rooms > 0 && rooms <= 500 && [20,40].includes(players)
  && Number.isInteger(spread) && spread >= 0 && spread <= 5000,
  'Usage: node scripts/load-rooms.mjs <1-500 rooms> <20 or 40 players> [answer spread in ms, 0-5000]')
const options = process.argv.slice(5)
const lessons = options.includes('--lessons')
const lesson = lessons && readFileSync(new URL('../client/public/synonyms.tsv',import.meta.url),'utf8')
  .trim().split(/\r?\n/).map(line => line.split('\t'))
const reconcile = options.includes('--poll')
const batch = Number(options.find(option => option.startsWith('--batch='))?.slice(8) ?? rooms)
assert.ok(options.every(option => option === '--poll' || option === '--lessons' || /^--batch=\d+$/.test(option))
  && Number.isInteger(batch) && batch > 0 && batch <= rooms, 'Invalid polling option or batch size')
const rounds = 10
const total = rooms * players
const samples = { start:[], scheduler:[], signal:[], clue:[], receipt:[], results:[] }
const usage = {}
const counts = { sockets:0, events:0, receipts:0, finished:0, errors:0, phaseReads:0, reconciliations:0, discrepancies:0 }
let failure
function fail(error) {
  counts.errors++
  failure ??= error
}
function summary(values) {
  values.sort((a,b) => a-b)
  const at = p => values[Math.ceil(p * values.length) - 1]
  return { n:values.length, p50:at(.5), p95:at(.95), p99:at(.99), max:at(1) }
}
async function until(label, check, ms) {
  const stop = Date.now()+ms
  while (!check()) {
    if (failure) throw failure
    if (Date.now() >= stop) throw new Error('Timed out waiting for '+label)
    await sleep(50)
  }
  if (failure) throw failure
}
async function pool(items, size, task) {
  let cursor = 0
  await Promise.all(Array.from({length:Math.min(size,items.length)},async () => {
    while (cursor < items.length && !failure) await task(items[cursor++])
  }))
}
function monitor(ids) {
  let busy = false
  const timer = setInterval(() => {
    if (busy) return
    busy = true
    execFile('docker',['stats','--no-stream','--format','{{.Name}} {{.CPUPerc}} {{.MemUsage}}',...ids],
      {timeout:10000}, (error,out) => {
        busy = false
        if (error) return
        for (const row of out.trim().split('\n')) {
          const [,service,cpu,mem,unit] = row.match(/-(app|web|db)-1 ([\d.]+)% ([\d.]+)(\w+)/) || []
          if (!service) continue
          const peak = usage[service] ??= {cpuPercent:0,MiB:0}
          peak.cpuPercent = Math.max(peak.cpuPercent,+cpu)
          peak.MiB = Math.max(peak.MiB,Math.round(mem * ({GiB:1024,MiB:1,KiB:1/1024}[unit] || 1)))
        }
      })
  },5000)
  return () => clearInterval(timer)
}

await withStack(async ({call,compose,sql}) => {
  const settings = {hostDisplayName:'Teacher',difficulty:'HARD',questionCount:rounds,
    questionType:'SYNONYM',maxPlayers:players,timePerQuestion:10}
  const groups = Array.from({length:rooms},(_,index) => ({index,members:[]}))
  const clients = []
  let closing = false
  const activeRooms = new Set()
  let peakRooms = 0
  const stop = monitor(compose('ps','-q').split(/\s+/))
  async function json(...args) { return JSON.parse((await call(...args)).text) }

  // Sample active-game traffic from the browser's periodic reconciliation path.
  async function refresh(c) {
    if (closing || c.done) return
    const check = await json(c.group.roomPath+'/presence',200,{},c.token)
    if (check.status === 'FINISHED') return
    assert.ok(check.status === 'ACTIVE' && check.sessionId === c.session && check.playerCount === players,
      'Membership diverged during play')
    if (check.revision > c.revision) {
      const state = await json(c.group.gamePath+'/state',200,null,c.token)
      assert.ok(state.sessionId === c.session,'Unexpected session on refresh')
      counts.phaseReads++
    }
    counts.reconciliations++
    if (!closing && !c.done) c.timer = setTimeout(() => refresh(c).catch(fail),12000 + (c.index*71)%8000)
  }

  async function handle(c, event) {
    const {group, token, socket} = c
    const {roomPath, gamePath} = group
    if (event.commandId) {
      assert.ok(event.commandId === c.pending && event.accepted,'Rejected or unexpected private receipt')
      samples.receipt.push(Date.now()-c.sent)
      counts.receipts++
      c.pending = null
      return
    }
    if (event.event === 'GAME_STARTING') {
      activeRooms.add(group.code)
      peakRooms = Math.max(peakRooms, activeRooms.size)
      c.session = event.sessionId
      if (lessons) group.session ??= c.session
      c.revision = event.revision
      const state = event.grid ? event : await json(gamePath+'/state',200,null,token)
      assert.ok(state.grid.flat().length === 20 && !state.questions && !state.myCell, 'Invalid countdown payload')
      assert.ok(state.phase === 'COUNTDOWN' && state.sessionId === c.session,'Missed countdown')
      c.deadline = state.deadline
      samples.start.push(Date.now()-group.started)
      if (reconcile) {
        c.timer = setTimeout(() => refresh(c).catch(fail),12000 + (c.index*71)%8000)
      }
      return
    }
    assert.ok(event.sessionId === c.session && event.revision === c.revision+1,'Missing or misrouted revision')
    c.revision++
    counts.events++
    const received = Date.now()
    if (event.event === 'GAME_END') {
      activeRooms.delete(group.code)
      c.done = true
      const result = await json(gamePath+'/results',200,null,token)
      samples.results.push(Date.now()-received)
      const own = result.scores.find(s => s.playerId === c.playerId)
      const grid = result.grid.flat()
      const correct = result.attempts.filter(a => grid[a.cellIndex] === result.questions[a.round-1].answer)
      const expected = result.attempts.reduce((n,a) => n+a.points,0) + (own?.bingoAchieved ? 200 : 0)
      if (!own || result.sessionId !== c.session || result.scores.length !== players ||
        result.attempts.length !== rounds || result.attempts.some((a,i) =>
          a.round !== i+1 || a.cellIndex !== c.picks[i] || a.correct !== (grid[a.cellIndex] === result.questions[i].answer)) ||
        own.correctCount !== correct.length || own.totalScore !== expected ||
        own.rank !== 1+result.scores.filter(s => s.totalScore > own.totalScore).length) counts.discrepancies++
      if (lessons) {
        assert.equal(result.questions.length,rounds)
        for (const [i,q] of result.questions.entries()) {
          const [answer,clue,definition,example] = group.lesson[i]
          assert.deepEqual([q.answer,q.clueWord,q.definition,q.example],[answer,clue,definition,example])
          if (c.playerId !== group.members[0].playerId && grid[c.picks[i]] === answer)
            group.expected[i].correct++
        }
      }
      counts.finished++
      return
    }
    const active = event.event === 'ROUND_ACTIVE'
    if (active) {
      samples.signal.push(received-c.deadline)
      if (event.serverTime) samples.scheduler.push(event.serverTime-c.deadline)
    }
    let phase = event
    if (!event.deadline) {
      // Previous clients read both roster and state to resolve every phase change.
      await json(roomPath,200,null,token)
      phase = await json(gamePath+'/state',200,null,token)
      counts.phaseReads += 2
    }
    assert.ok(phase.revision === event.revision && phase.sessionId === c.session,'Stale snapshot')
    c.deadline = phase.deadline
    if (!active) return
    assert.ok(phase.currentQuestion?.clueWord && !phase.currentQuestion.answer && !c.pending && phase.currentRound === c.picks.length+1,'Invalid clue or lost receipt')
    samples.clue.push(Date.now()-(phase.deadline-10000))
    const round = phase.currentRound
    if (lessons) assert.deepEqual(phase.currentQuestion, {
      clueType:'SYNONYM',clueWord:group.lesson[round-1][1]
    })
    const cellIndex = (round * 7 + c.index) % 20
    c.picks.push(cellIndex)
    await sleep((c.index*977 + round*353) % (spread+1))
    if (closing) return
    c.pending = randomUUID()
    c.sent = Date.now()
    socket.send('SEND\ndestination:/app/game/'+group.code+'/answer\ncontent-type:application/json\n\n'+
      JSON.stringify({sessionId:c.session,round,cellIndex,commandId:c.pending})+'\0')
  }
  function connect(group, member) {
    const socket = new WebSocket('wss://localhost:18443/ws/websocket')
    const client = {group, ...member, socket, index:clients.length, picks:[]}
    clients.push(client)
    socket.onopen = () => socket.send('CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer '+member.token+'\n\n\0')
    socket.onmessage = ({data}) => {
      if (closing) return
      for (const frame of data.split('\0')) {
        if (frame.startsWith('CONNECTED')) {
          socket.send('SUBSCRIBE\nid:game\ndestination:/topic/game/'+group.code+'\n\n\0')
          socket.send('SUBSCRIBE\nid:receipt\ndestination:/user/queue/receipts\n\n\0')
          counts.sockets++
        } else if (frame.startsWith('MESSAGE')) {
          try { handle(client,JSON.parse(frame.slice(frame.indexOf('\n\n')+2))).catch(fail) }
          catch { fail(new Error('Invalid event')) }
        } else if (frame.startsWith('ERROR')) fail(new Error('STOMP error'))
      }
    }
    socket.onerror = () => { if (!closing) fail(new Error('WSS error')) }
    socket.onclose = () => { if (!closing) fail(new Error('Disconnected')) }
  }
  async function launch(cohort) {
    await pool(cohort,12,async group => {
      const options = {...settings}
      if (lessons) {
        // Rotate the lesson so a misrouted question cannot pass a value check.
        group.lesson = lesson.map((_,i) => lesson[(group.index+i)%rounds])
        options.vocabulary = group.lesson.map(fields => fields.join('\t')).join('\n')
        group.expected = group.lesson.map((_,i) => ({round:i+1,correct:0,skipped:0}))
      }
      const host = await json('/api/rooms',201,options)
      group.code = host.roomCode
      group.roomPath = '/api/rooms/'+group.code
      group.gamePath = '/api/game/'+group.code
      group.members.push(host)
      for (let i=1;i<players;i++) group.members.push(await json(group.roomPath+'/join',200,{displayName:'Player'+i}))
    })
    for (const group of cohort) {
      if (failure) throw failure
      for (const member of group.members) connect(group,member)
      await sleep(75)
    }
    await until('connections',() => counts.sockets === clients.length,30000)
    await sleep(800)
    await pool(cohort,16,async group => {
      group.started = Date.now()
      await call(group.roomPath+'/start',202,{},group.members[0].token)
    })
  }

  const progress = setInterval(() => console.log('Progress',JSON.stringify(counts)),20000)
  try {
    console.log('Running', rooms,'rooms x',players,'players with',spread,'ms submission spread')
    for (let offset=0;offset<rooms;offset+=batch) {
      if (counts.finished) throw new Error('Ramp took longer than a full game')
      await launch(groups.slice(offset,offset+batch))
    }
    await until('results',() => counts.finished === total,165000)
    assert.equal(peakRooms,rooms,'Rooms did not overlap')
    assert.equal(counts.events,total*rounds*2)
    assert.equal(counts.receipts,total*rounds)
    assert.equal(counts.discrepancies,0)
    assert.equal(sql('select count(*) from player_responses where command_id is not null'),String(total*rounds))
    assert.equal(sql('select count(*) from player_scores where rank is not null'),String(total))
    if (lessons) {
      await pool(groups,10,async group => {
        const path = group.gamePath+'/insights'
        const report = await json(path,200,null,group.members[0].token)
        assert.deepEqual(report,{sessionId:group.session,suppressed:false,learners:players-1,rounds:group.expected})
        await call(path,403,null,group.members[1].token)
        if (rooms > 1) await call(path,403,null,groups[(group.index+1)%rooms].members[0].token)
      })
      if (failure) throw failure
      console.log('Verified custom lessons and host reports for',rooms,'rooms and',total,'players')
    }
    console.log('PASS')
  } finally {
    closing = true
    clearInterval(progress)
    stop()
    for (const client of clients) {
      clearTimeout(client.timer)
      client.socket.close()
    }
    console.log('Report',JSON.stringify({rooms,players,spread,reconcile,lessons,batch,peakRooms,counts,usage,
      outstandingEvents:total*rounds*2-counts.events,outstandingReceipts:total*rounds-counts.receipts,
      ms:Object.fromEntries(Object.entries(samples).map(([key,v]) => [key,summary(v)]))}))
  }
}, {rooms,players})
