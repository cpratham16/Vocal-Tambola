// A direct, private-network benchmark. Does not open a backend port on the host.
import assert from 'node:assert/strict'
import { execFileSync, spawn } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { withStack } from './isolated-stack.mjs'

const rooms = Number(process.argv[2])
const players = Number(process.argv[3])
assert.ok(Number.isInteger(rooms) && rooms > 0 && rooms <= 500 && [20,40].includes(players),
  'Usage: node scripts/load-direct.mjs <1-500 rooms> <20 or 40 players>')
const image = 'wordbingo-driver:' + randomUUID()
function docker(...args) {
  return execFileSync('docker',args,{stdio:['ignore','pipe','inherit'],encoding:'utf8'}).trim()
}
docker('build','-q','-t',image,'scripts/scale')
try {
  await withStack(async ({compose,sql,project}) => {
    const name = project + '-driver'
    const ids = compose('ps','-q').split(/\s+/)
    console.log('Direct Spring HTTP and WebSocket run',rooms,'rooms x',players,'players')
    const child = spawn('docker',['run','--rm','--name',name,'--network',project+'_ingress',
      '--memory','1100m','--ulimit','nofile=65536:65536','--read-only','--cap-drop=ALL',
      '-e','GOMEMLIMIT=800MiB','-e','GOMAXPROCS=2',image,String(rooms),String(players)],{stdio:'inherit'})
    const resource = setInterval(() => {
      try {
        console.log(docker('stats','--no-stream','--format','{{.Name}} {{.CPUPerc}} {{.MemUsage}}',...ids,name))
        const stats = compose('exec','-T','app','wget','-T','3','-qO-','http://127.0.0.1:9090/actuator/prometheus')
        console.log(stats.split('\n').filter(s => /^(jvm_gc_(pause_seconds_sum|live_data_size_bytes|max_data_size_bytes|overhead)|hikaricp_connections_pending)/.test(s)).join('\n'))
      } catch { /* Container shutdown can overlap the last sample. */ }
    },15000)
    const watchdog = setTimeout(() => {
      try { docker('stop','-t','5',name) } catch { /* Already stopped. */ }
    }, 15*60*1000)
    try {
      const code = await new Promise((resolve,reject) => {
        child.once('error',reject)
        child.once('close',resolve)
      })
      assert.equal(code,0,'Driver failed')
    } finally {
      clearInterval(resource)
      clearTimeout(watchdog)
    }
    assert.equal(sql("select count(*) from rooms where status='FINISHED'"),String(rooms))
    assert.equal(sql('select count(*) from player_scores where rank is not null'),String(rooms*players))
    assert.equal(sql('select count(*) from player_responses where command_id is not null'),String(rooms*players*10))
    console.log('PASS: database counts verified')
  }, {rooms,players,direct:true})
} finally {
  docker('image','rm',image)
}
