import { execFileSync } from 'node:child_process'
import { readFileSync, existsSync } from 'node:fs'

const git = (...args) => execFileSync('git', args, { maxBuffer: 32 * 1024 * 1024 })
const files = git('ls-files', '-z').toString().split('\0').filter(Boolean)
const blocked = /(^|\/)([^/]*\.env[^/]*|\.npmrc|id_rsa|id_ed25519|secrets|DB_ADMIN_PASS|DB_PASS|JWT_SECRET|BANK_TOKEN|GROQ_API_KEY|node_modules|target|dist|\.review)(\/|$)|\.(pem|pfx|key|p12|jks|keystore|dump|backup|crt|p8|kdbx|tfstate.*)$/i
const history = git('log', '--all', '--format=', '--name-only', '-z').toString().split('\0')
if (history.some(path => blocked.test(path))) throw Error('Blocked path in Git history')
const secrets = new Set()
for (const path of ['.env', 'server/.env', 'mcp-server/.env', 'client/.env']) {
  if (!existsSync(path)) continue
  for (const line of readFileSync(path, 'utf8').split(/\r?\n/)) {
    const pair = line.match(/^\s*(?:export\s+)?([\w]+)\s*=\s*(.*)$/)
    if (!pair || !/pass|secret|token|api_?key|private_?key/i.test(pair[1])) continue
    const value = pair[2].replace(/\s+#.*$/, '').trim().replace(/^['"]|['"]$/g, '')
    if (value.length >= 12 && !/^(your_|replace_|change_me)/i.test(value)) secrets.add(value)
  }
}
for (const path of files) {
  if (blocked.test(path)) {
    throw Error('Blocked file in Git index: ' + path)
  }
  const blob = git('show', ':' + path)
  if ([...secrets].some(value => blob.includes(value))) throw Error('Local secret detected in ' + path)
}
console.log('Checked ' + files.length + ' tracked paths and staged content')
