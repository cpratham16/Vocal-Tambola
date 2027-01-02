import { expect, test } from '@playwright/test'
import jsQR from 'jsqr'
import AxeBuilder from '@axe-core/playwright'

const board = page => page.getByRole('region', { name: 'Word board' }).getByRole('button')
const standings = page => page.getByRole('list', { name: 'Scoreboard' }).getByRole('listitem')

const lesson = [
  'swift|rapid|Moving quickly.|A swift fox ran past.',
  'calm|peaceful|Free from worry.|The lake was calm.',
  'small|tiny|Little in size.|A small bird sang.',
  'glad|happy|Feeling pleasure.|I am glad to see you.',
  'quiet|silent|Making little noise.|The hall was quiet.',
  'brave|bold|Ready to face danger.|A brave child spoke.',
  'large|big|Great in size.|A large bus arrived.',
  'bright|shining|Giving off light.|A bright star rose.',
  'clever|smart|Quick to understand.|The clever dog learned.',
  'warm|mild|Slightly hot.|The tea was warm.',
]

async function create(page, name, custom = false) {
  await page.getByLabel('Your Name').fill(name)
  await page.getByLabel('Max Players').selectOption('40')
  await page.getByLabel('Difficulty').selectOption('HARD')
  await page.getByLabel('Questions').selectOption('10')
  await page.getByLabel('Timer (sec)').selectOption('10')
  await page.getByLabel('Question Type').selectOption('SYNONYM')
  if (custom) {
    await page.getByLabel('Use custom vocabulary').check()
    await page.getByRole('textbox',{name:/Word .* Clue/}).fill(lesson[0])
    await page.locator('form button[type="submit"]').click()
    await expect(page.getByText(/Add exactly 10 rows/)).toBeVisible()
    await page.getByLabel(/Import .txt/).setInputFiles({
      name:'lesson.tsv', mimeType:'text/tab-separated-values',
      buffer:Buffer.from(lesson.join('\r\n').replaceAll('|','\t'))
    })
    await expect(page.getByText(/10 rows ready/)).toBeVisible()
  }
  await page.locator('form button[type="submit"]').click()
  await expect(page).toHaveURL(/\/lobby$/)
  return page.url().split('/').at(-2)
}

async function join(page, code, name) {
  await page.goto('/')
  await page.getByRole('button', { name: 'Join Room' }).click()
  await page.getByLabel('Room Code').fill(code)
  await page.getByLabel('Your Name').fill(name)
  await page.locator('form button[type="submit"]').click()
  await expect(page.getByText('Waiting for host', { exact: false })).toBeVisible()
}

async function accessible(page) {
  const { violations } = await new AxeBuilder({ page }).analyze()
  expect(violations.filter(v => ['critical','serious'].includes(v.impact))
    .map(v => [v.id, v.nodes.map(n => [n.target,n.failureSummary])])).toEqual([])
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true)
}

test('play through two matches with reload, reconnection and removal', async ({ browser, page, request }) => {
  const sockets = []
  page.on('websocket', ws => sockets.push(new URL(ws.url()).protocol))
  const guestContext = await browser.newContext({ viewport: { width: 375, height: 800 } })
  const guest = await guestContext.newPage()
  const visitor = await browser.newPage()
  await page.setViewportSize({ width: 320, height: 720 })
  await page.goto('/')
  const code = await create(page, 'Teacher')
  await page.reload()
  await expect(page.getByText('Need at least 2 players')).toBeVisible()
  await page.getByText('Share QR code and link').click()
  const link = await page.getByLabel('Invite link').inputValue()
  expect(link).toBe(new URL('/?join=' + code, page.url()).href)
  const pixels = await page.getByRole('img', {name:'Scan to join this room'}).evaluate(async svg => {
    const image = new Image()
    image.src = 'data:image/svg+xml,' + encodeURIComponent(new XMLSerializer().serializeToString(svg))
    await image.decode()
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 448
    const ctx = canvas.getContext('2d')
    ctx.drawImage(image,0,0,448,448)
    return Array.from(ctx.getImageData(0,0,448,448).data)
  })
  const decoded = jsQR(Uint8ClampedArray.from(pixels),448,448)
  expect(decoded?.data).toBe(link)
  await guest.goto(decoded.data)
  await expect(guest.getByLabel('Room Code')).toHaveValue(code)
  await expect(guest.getByLabel('Your Name')).toHaveValue('')
  await guest.getByLabel('Your Name').fill('Learner')
  await guest.locator('form button[type="submit"]').click()
  await expect(guest.getByText('Waiting for host',{exact:false})).toBeVisible()
  await join(visitor, code, 'Visitor')
  await page.getByRole('button', { name: 'Start Game' }).click()
  await expect(board(page)).toHaveCount(20)
  await expect(board(guest)).toHaveCount(20)
  expect(await board(page).allTextContents()).toEqual(await board(guest).allTextContents())
  await board(page).first().click()
  await expect(page.getByText('Answer saved')).toBeVisible()
  await page.reload()
  await expect(board(page).first()).toHaveAttribute('aria-pressed','true')
  await guest.context().setOffline(true)
  await expect(guest.getByText('Reconnecting to the room…')).toBeVisible()
  await expect(board(guest).first()).toBeDisabled()
  await page.getByText('Manage players').click()
  await page.getByRole('button', { name: 'Remove Visitor' }).click()
  await expect(visitor.getByLabel('Your Name')).toBeVisible()
  await visitor.close()
  await guest.context().setOffline(false)
  await expect(guest.getByRole('heading',{ name: /Round [2-9] of 10/ })).toBeVisible({ timeout: 22000 })
  await board(guest).first().click()
  await expect(guest.getByText('Answer saved')).toBeVisible()
  await guest.setViewportSize({ width: 800, height: 375 })
  await accessible(guest)
  await expect(page).toHaveURL(/\/results$/, { timeout: 160000 })
  await guest.reload()
  for (const p of [page,guest]) {
    await expect(standings(p)).toHaveCount(2)
    await expect(p.getByRole('heading', { level: 3 })).toHaveCount(10)
    await expect(p.getByText('Visitor', { exact:true })).toHaveCount(0)
  }
  const firstReview = p => p.getByRole('heading', { level: 3 }).first().locator('..')
  await expect(firstReview(page)).not.toContainText('Skipped')
  await expect(firstReview(guest)).toContainText('Skipped')
  expect(sockets.length).toBeGreaterThan(0)
  if (process.env.E2E_RELEASE) expect(sockets.every(protocol => protocol === 'wss:')).toBe(true)
  await expect(guest.getByText('Teacher dashboard')).toHaveCount(0)
  await page.getByRole('button',{name:'View class results'}).click()
  await expect(page.getByText(/At least 3 learners/)).toBeVisible()
  const scores = await standings(guest).allTextContents()
  const quiz = guest.getByRole('region',{name:'Private practice'})
  await quiz.getByRole('button',{name:/Practice missed words/}).click()
  await quiz.getByRole('button').first().click()
  await expect(quiz.getByText(/Correct!|Answer ·/)).toBeVisible()
  await quiz.getByRole('button',{name:'Next word'}).click()
  await expect(quiz.getByText(/Word 2 of/)).toBeVisible()
  await quiz.getByRole('button',{name:'End practice'}).click()
  expect(await standings(guest).allTextContents()).toEqual(scores)
  await accessible(page)
  await page.getByText('Play Again').click()
  expect(await page.evaluate(() => sessionStorage.getItem('wordbingo.member') === null)).toBe(true)
  await guest.getByText('Play Again').click()
  // Exercise the Web Speech contract in headless Chromium with a local test voice.
  await page.evaluate(() => {
    window.spoken = []
    const synth = new EventTarget()
    synth.getVoices = () => [{localService:true,lang:'en-US'}]
    synth.cancel = () => {}
    synth.speak = phrase => window.spoken.push(phrase.text)
    Object.defineProperty(window,'speechSynthesis',{configurable:true,value:synth})
    window.SpeechSynthesisUtterance = class { constructor(text) { this.text = text } }
  })
  await guest.addInitScript(() => Object.defineProperty(window,'speechSynthesis',{configurable:true,value:undefined}))
  const second = await create(page, 'New host', true)
  await expect(page.getByText(/Custom vocabulary ·/)).toBeVisible()
  expect(second).not.toBe(code)
  await join(guest,second,'New guest')
  for (const displayName of ['Ann','Ben']) {
    const resp = await request.post('/api/rooms/'+second+'/join',{data:{displayName}})
    expect(resp.ok()).toBe(true)
  }
  await expect(page.getByText('4 / 40 players')).toBeVisible()
  await page.getByRole('button',{name:'Start Game'}).click()
  await expect(board(page)).toHaveCount(20)
  await expect(board(page).first()).toHaveAttribute('aria-pressed','false')
  await expect(guest.getByText(/Read-aloud needs/)).toBeVisible()
  await expect(page.getByRole('heading',{name:'rapid',exact:true})).toBeVisible()
  expect(await page.evaluate(() => window.spoken)).toEqual([])
  await page.getByLabel('Read clues aloud').check()
  await expect.poll(() => page.evaluate(() => window.spoken)).toEqual(['Find the synonym of rapid'])
  await page.getByRole('button',{name:'Replay clue'}).click()
  await expect.poll(() => page.evaluate(() => window.spoken.length)).toBe(2)
  await expect(page.getByRole('heading',{name:'peaceful',exact:true})).toBeVisible({timeout:18000})
  expect(await page.evaluate(() => window.spoken.at(-1))).toBe('Find the synonym of peaceful')
  await page.getByLabel('Read clues aloud').uncheck()
  await expect(guest).toHaveURL(/\/results$/, {timeout:160000})
  await page.getByRole('button',{name:'Pronounce swift',exact:true}).click()
  expect(await page.evaluate(() => window.spoken)).toEqual([
    'Find the synonym of rapid','Find the synonym of rapid','Find the synonym of peaceful','swift'
  ])
  await expect(guest.getByText('A swift fox ran past.',{exact:true})).toBeVisible()
  await expect(standings(page)).toHaveCount(4)
  await expect(standings(page).filter({hasText:'0 pts'})).toHaveCount(4)
  await page.getByRole('button',{name:'View class results'}).click()
  await expect(page.getByText('3 learners · 0% correct · 30 skipped')).toBeVisible()
  await page.getByText('All words',{exact:true}).click()
  await expect(page.getByText('0 correct · 0 wrong · 3 skipped')).toHaveCount(10)
  await accessible(page)
  await expect(standings(guest).filter({hasText:'New host'})).toHaveCount(1)
  // Everyone skipped the second match. Start with two choices and build up.
  const adaptive = guest.getByRole('region',{name:'Private practice'})
  await adaptive.getByRole('button',{name:'Practice missed words (10)'}).click()
  const choices = adaptive.getByRole('group',{name:'Answer choices'}).getByRole('button')
  for (let i=0; i<10; i++) {
    await expect(choices).toHaveCount([2,2,4,4,6,4,4,6,6,6][i])
    const prompt = await adaptive.getByText(/^Synonym of /).innerText()
    const answer = lesson.map(row => row.split('|')).find(([,clue]) => prompt === 'Synonym of ' + clue)[0]
    if (i === 4) {
      const wrong = (await choices.allTextContents()).find(word => word.trim() !== answer)
      await adaptive.getByRole('button',{name:wrong.trim(),exact:true}).click()
      await expect(adaptive.getByText('Answer · '+answer,{exact:true})).toBeVisible()
    } else {
      await adaptive.getByRole('button',{name:answer,exact:true}).click()
      await expect(adaptive.getByText('Correct!',{exact:true})).toBeVisible()
    }
    await adaptive.getByRole('button',{name:i===9 ? 'See practice score' : 'Next word'}).click()
  }
  await expect(adaptive.getByText('Practice complete · 9 of 10 correct')).toBeVisible()
  await expect(standings(guest).filter({hasText:'0 pts'})).toHaveCount(4)
  await adaptive.getByLabel('Adaptive difficulty').uncheck()
  await adaptive.getByRole('button',{name:'Practice again'}).click()
  await expect(choices).toHaveCount(4)
  await page.getByRole('button',{name:'Set up next class game'}).click()
  await expect(page.getByLabel('Difficulty')).toHaveValue('MEDIUM')
  await expect(page.getByLabel('Your Name')).toHaveValue('')
  await expect(page.getByLabel('Use custom vocabulary')).not.toBeChecked()
  await guest.getByRole('button',{name:'Set up my next game'}).click()
  await expect(guest.getByLabel('Difficulty')).toHaveValue('MEDIUM')
  await guest.getByLabel('Difficulty').selectOption('EASY')
  await expect(guest.getByLabel('Difficulty')).toHaveValue('EASY')
  await guestContext.close()
})

test('classroom capacity, zoom, clipboard fallback and host handover', async ({page, browser, request}) => {
  await page.setViewportSize({width:768,height:920})
  await page.goto('/')
  await page.evaluate(() => { document.documentElement.style.zoom = '2' })
  const code = await create(page, 'Teacher')
  await page.evaluate(() => Object.defineProperty(navigator, 'clipboard', { value: undefined }))
  await page.getByLabel('Copy room code').click()
  await expect(page.getByText(/Copy failed/)).toBeVisible()
  const guest = await browser.newPage({viewport:{width:320,height:720}})
  await join(guest,code,'Deputy')
  for (let i = 0; i < 38; i++) {
    const r = await request.post('/api/rooms/' + code + '/join',{data:{displayName:'Student'+i}})
    expect(r.status()).toBe(200)
  }
  const overflow = await request.post('/api/rooms/' + code + '/join',{data:{displayName:'Extra'}})
  expect(overflow.status()).toBe(409)
  await expect(page.getByText('40 / 40 players')).toBeVisible()
  const waitingContext = await browser.newContext({viewport:{width:375,height:720}})
  const waiting = await waitingContext.newPage()
  await waiting.goto('/')
  await waiting.getByRole('button', {name:'Join Room'}).click()
  await waiting.getByLabel('Room Code').fill(code)
  await waiting.getByLabel('Your Name').fill('Late learner')
  const retry = waiting.locator('form button[type="submit"]')
  await retry.click()
  await expect(waiting.getByRole('alert')).toContainText('This room is full')
  await expect(waiting.getByLabel('Your Name')).toHaveValue('Late learner')
  await expect(waiting.getByLabel('Room Code')).toHaveValue(code)
  expect(await waiting.evaluate(() => sessionStorage.getItem('wordbingo.member') === null)).toBe(true)
  await accessible(waiting)
  await accessible(page)
  await page.getByText('Leave',{exact:true}).click()
  await expect(guest.getByRole('button',{name:'Start Game'})).toBeEnabled()
  await expect(guest.getByText('39 / 40 players')).toBeVisible()
  await retry.click()
  await expect(waiting.getByText('Waiting for host', {exact:false})).toBeVisible()
  await expect(guest.getByText('40 / 40 players')).toBeVisible()
  await expect(guest.getByText('Late learner', {exact:true})).toBeVisible()
  await waitingContext.close()
  await guest.close()
})

test('separate classrooms isolate rosters, controls and saved links', async ({browser,page,request}) => {
  const other = await browser.newPage()
  const student = await browser.newPage()
  try {
    await page.goto('/')
    await other.goto('/')
    const first = await create(page,'North teacher')
    const second = await create(other,'South teacher')
    expect(second).not.toBe(first)
    await join(student, first.toLowerCase(), 'North learner')
    await expect(page.getByRole('button', {name:'Start Game'})).toBeEnabled()
    await expect(student.getByRole('button', {name:'Start Game'})).toHaveCount(0)
    await expect(other.getByText('Need at least 2 players')).toBeVisible()
    await expect(other.getByText('North learner')).toHaveCount(0)
    // A room code and a different classroom's membership grant no access.
    for (const resource of ['state','results']) {
      const res = await request.get('/api/game/' + first + '/' + resource)
      expect(res.status()).toBe(401)
    }
    await student.goto('/room/' + second + '/lobby')
    await expect(student.getByLabel('Your Name')).toBeVisible()
    await expect(student.getByText('South teacher')).toHaveCount(0)
    await student.goto('/room/' + first + '/lobby')
    await expect(student.getByText('Waiting for host', {exact:false})).toBeVisible()
    await student.getByRole('button', {name:'Leave', exact:true}).click()
    await expect(student.getByLabel('Your Name')).toBeVisible()
    await expect(page.getByText('Need at least 2 players')).toBeVisible()
    await student.goto('/room/' + first + '/lobby')
    await expect(student.getByLabel('Your Name')).toBeVisible()
    await expect(student.getByText('North teacher')).toHaveCount(0)
  } finally {
    await student.close()
    await other.close()
  }
})

test('home form supports keyboard input and accessible errors', async ({page}) => {
  await page.goto('/')
  await page.getByLabel('Your Name').focus()
  await page.keyboard.press('Tab')
  await expect(page.getByLabel('Difficulty')).toBeFocused()
  await page.locator('form button[type="submit"]').click()
  await expect(page.getByLabel('Your Name')).toHaveAccessibleDescription('Min 2 chars')
  await accessible(page)
})
