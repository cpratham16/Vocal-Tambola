// Exercise the production build, same-origin proxy and real database in Chromium.
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { mkdtempSync, writeFileSync, unlinkSync, rmdirSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { connect } from 'node:tls'
import { withStack } from './isolated-stack.mjs'

await withStack(async ({ca,call}) => {
  await call('/health')
  // Verify the chain and hostname first. Chromium trusts only this server
  // key in addition to its normal roots. The host trust store is untouched.
  const pin = await new Promise((resolve,reject) => {
    const socket = connect({host:'127.0.0.1',port:18443,servername:'localhost',ca}, () => {
      const spki = socket.getPeerX509Certificate().publicKey.export({type:'spki',format:'der'})
      resolve(createHash('sha256').update(spki).digest('base64'))
      socket.end()
    })
    socket.setTimeout(10000, () => socket.destroy(new Error('TLS handshake timeout')))
    socket.on('error',reject)
  })
  const dir = mkdtempSync(join(tmpdir(),'wordbingo-browser-'))
  const path = join(dir,'test-ca.crt')
  writeFileSync(path,ca,{flag:'wx'})
  try {
    execFileSync(process.execPath,['node_modules/@playwright/test/cli.js','test'],{
      cwd:'client',stdio:'inherit', timeout:580000,
      env:{...process.env, E2E_RELEASE:'1', E2E_SPKI:pin, NODE_EXTRA_CA_CERTS:path}
    })
  } finally {
    unlinkSync(path)
    rmdirSync(dir)
  }
},{browser:true})
