// Runs only against a fresh Compose project and loopback ports. Never target a real installation.
import { execFileSync } from 'node:child_process'
import { setDefaultCACertificates } from 'node:tls'
import { randomBytes } from 'node:crypto'
import { mkdtempSync, mkdirSync, writeFileSync, unlinkSync, rmdirSync } from 'node:fs'
import { Agent, request } from 'node:https'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'

export async function withStack(run, load) {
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
  const files = ['-f','compose.production.yml']
  if (load?.browser) {
    // Allow only this loopback origin for the disposable browser rehearsal.
    env.MAX_ROOMS = '6'
    const override = join(dir,'load.json')
    writeFileSync(override, JSON.stringify({services:{app:{environment:{
      APP_ORIGINS:'https://localhost:18443'
    }}}}))
    files.push('-f',override)
  } else if (load) {
    env.MAX_ROOMS = String(load.rooms)
    env.MAX_SOCKETS = String(load.rooms * load.players + 16)
    // All synthetic clients use one address. Keep the production IP limits unchanged.
    const override = join(dir,'load.json')
    const population = load.rooms * load.players
    const app = { environment:{
      APP_CREATESPERMINUTE:String(Math.max(30,load.rooms)),
      APP_JOINSPERMINUTE:String(Math.max(180,population)),
      APP_RATEKEYS:String(Math.max(20000,population*5+100))
    }}
    if (load.direct || load.https) {
      files.push('-f','compose.scale.yml')
      if (population <= 10000) {
        app.mem_limit = '2800m'
        app.environment.JAVA_TOOL_OPTIONS = '-XX:ActiveProcessorCount=4 -Xmx1440m -XX:+UseG1GC -XX:MaxGCPauseMillis=50 -XX:+ExitOnOutOfMemoryError'
      }
    }
    const settings = {services:{app}}
    if (load.https) {
      // The TLS driver has no route to Spring or PostgreSQL.
      settings.networks = {front:{internal:true}}
      settings.services.web = {networks:['front']}
    }
    writeFileSync(override, JSON.stringify(settings))
    files.push('-f',override)
  }
  function compose(...args) {
    return execFileSync('docker',['compose','-p',project,...files,...args],
      { env, encoding:'utf8', stdio:['ignore','pipe','inherit'] }).trim()
  }
  const db = (...args) => compose('exec','-T','db', ...args)
  const sql = (query, target = 'wordbingo') =>
    db('psql','-U','bootstrap','-d',target,'-v','ON_ERROR_STOP=1','-Atc',query)
  let ca
  // Keep the HTTP request queue inside the timed operation, and reuse TLS
  // sessions instead of opening hundreds of fresh connections on GAME_END.
  const agent = new Agent({keepAlive:true, maxSockets:48, maxFreeSockets:48, timeout:30000})
  function call(path, expected = 200, body, token) {
    const headers = { Host: 'localhost', Origin: 'https://localhost' }
    if (body) headers['Content-Type'] = 'application/json'
    if (token) headers.Authorization = 'Bearer ' + token
    return new Promise((resolve,reject) => {
      const req = request({ hostname:'127.0.0.1', port:18443, servername:'localhost', ca, agent,
        path, method:body ? 'POST' : 'GET', headers, timeout:12000 }, res => {
        let text = ''; res.setEncoding('utf8')
        res.on('error',reject)
        res.on('data', part => { text += part })
        res.on('end', () => {
          if (res.statusCode !== expected) {
            let reason = ''
            try {
              const code = JSON.parse(text).error
              if (['DRAINING','ROOM_CAPACITY','NOT_READY','BUSY','TOO_MANY_REQUESTS',
                'GAME_ALREADY_STARTED','ROOM_FULL','MEMBERSHIP_REQUIRED','ACCESS_DENIED'].includes(code))
                reason = ' (' + code + ')'
            } catch { /* Never include arbitrary response bodies or credentials in diagnostics. */ }
            return reject(new Error(path + ' returned ' + res.statusCode + reason + ', expected ' + expected))
          }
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
  const imageNames = ['web','backend'].map(name => 'wordbingo-' + name + ':' + project)
  try {
    mkdirSync(control)
    for (const key of keys) writeFileSync(key,randomBytes(48).toString('hex'),{mode:0o444,flag:'wx'})
    compose('config','-q')
    compose('up','--build','--wait','--wait-timeout','180')
    ca = compose('exec','-T','web','cat','/data/caddy/pki/authorities/local/root.crt')
    setDefaultCACertificates([ca])
    await run({compose, db, sql, call, eventually, marker, project, ca})
  } catch (error) {
    try {
      // Proxy logs can contain request headers. Emit only allowlisted categories.
      const web = compose('logs','--no-log-prefix','--tail','100','web')
      const categories = ['connection reset by peer','broken pipe','i/o timeout','connection refused',
        'cannot assign requested address','too many open files','EOF','context canceled','timeout awaiting response headers']
      const causes = new Set()
      for (const line of web.split('\n')) {
        try {
          const entry = JSON.parse(line)
          if (entry.level === 'error') causes.add(categories.find(c => entry.msg?.includes(c)) ?? 'other')
        } catch { /* No raw output. */ }
      }
      if (causes.size) console.error('Caddy failure categories', [...causes].join(', '))
      const log = compose('logs','--tail','400','app','db')
      for (const line of log.split('\n').filter(line => /Caused by:|ERROR|FATAL|Error:|RejectedExecution|TaskRejected|ownership lost|preparation failed/.test(line)).slice(-8)) {
        if (!/secret|password|jwt|token|bearer/i.test(line)) console.error(line.slice(0,400))
      }
    } catch { /* Preserve the original error. */ }
    throw error
  } finally {
    agent.destroy()
    try {
      compose('down','--volumes','--remove-orphans')
    } finally {
      for (const name of imageNames) {
        try { execFileSync('docker',['image','rm',name],{stdio:'ignore'}) } catch { /* Build may have failed. */ }
      }
      for (const file of [...keys,marker]) {
        try { unlinkSync(file) } catch (error) { if (error.code !== 'ENOENT') throw error }
      }
      if (load) unlinkSync(join(dir,'load.json'))
      for (const path of [control,dir]) {
        try { rmdirSync(path) } catch (error) { if (error.code !== 'ENOENT') throw error }
      }
    }
  }
}
