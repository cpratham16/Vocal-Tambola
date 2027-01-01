// Private Compose network only. --https exercises Caddy without a host backend port.
import assert from 'node:assert/strict'
import { execFileSync, spawn } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { withStack } from './isolated-stack.mjs'

const rooms = Number(process.argv[2])
const players = Number(process.argv[3])
const https = process.argv[4] === '--https'
assert.ok(process.argv.length === (https ? 5 : 4) && Number.isInteger(rooms) && rooms > 0 && rooms <= 500 && [20,40].includes(players),
  'Usage: node scripts/load-direct.mjs <1-500 rooms> <20 or 40 players> [--https]')
const image = 'wordbingo-driver:' + randomUUID()
function docker(...args) {
  return execFileSync('docker',args,{stdio:['ignore','pipe','inherit'],encoding:'utf8'}).trim()
}
docker('build','-q','-t',image,'scripts/scale')
try {
  await withStack(async ({compose,sql,project,ca}) => {
    const name = project + '-driver'
    const ids = compose('ps','-q').split(/\s+/)
    console.log(https ? 'Caddy HTTPS and WSS run' : 'Direct Spring HTTP and WebSocket run',rooms,'rooms x',players,'players')
    sql('create extension if not exists pg_stat_statements')
    function databaseStats() {
      // Print only aggregate counters and fixed labels, never SQL or parameters.
      console.log(sql(`
        select 'query', case
          when query ilike '%with slot as%' or query ilike '%with submitted as%' then 'answer'
          when query ilike '%with member as%' then 'presence'
          when query ilike '%insert into player_responses%' then 'misses'
          when query ilike '%update player_scores%' then 'scores'
          when query ilike '%from player_responses%' then 'responses'
          when query ilike '%from player_scores%' then 'standings'
          when query ilike '%from players%' then 'players'
          when query ilike '%game_sessions%' then 'sessions'
          else 'other' end,
          calls,round(total_plan_time::numeric),round(total_exec_time::numeric),
          round(max_exec_time::numeric),shared_blks_hit/greatest(1,calls)
        from pg_stat_statements where userid='wordbingo'::regrole
        order by total_exec_time+total_plan_time desc limit 6`))
      console.log(sql(`
        select 'scans',relname,seq_scan,seq_tup_read,idx_scan,n_live_tup
        from pg_stat_user_tables where relname in
        ('rooms','players','game_sessions','player_scores','player_responses')`))
    }
    const child = spawn('docker',['run','--rm','-i','--name',name,'--network',project+(https ? '_front' : '_ingress'),
      '--memory',https ? '2400m' : '1100m','--ulimit','nofile=65536:65536','--read-only','--cap-drop=ALL',
      '-e',https ? 'GOMEMLIMIT=1800MiB' : 'GOMEMLIMIT=800MiB','-e','GOMAXPROCS=2',
      image,String(rooms),String(players),...(https ? ['--https'] : [])],{stdio:['pipe','inherit','inherit']})
    child.stdin.on('error',error => { if (error.code !== 'EPIPE') console.error(error.code) })
    child.stdin.end(https ? ca : '')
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
      databaseStats()
    }
    assert.equal(sql("select count(*) from rooms where status='FINISHED'"),String(rooms))
    assert.equal(sql('select count(*) from player_scores where rank is not null'),String(rooms*players))
    assert.equal(sql('select count(*) from player_responses where command_id is not null'),String(rooms*players*10))
    console.log('PASS: database counts verified')
  }, {rooms,players,direct:!https,https})
} finally {
  docker('image','rm',image)
}
