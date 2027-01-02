import { expect, it } from 'vitest'
import { roomError } from './roomErrors'

it('gives a different recovery action for a full room, a game in play and admission limits', () => {
  const message = error => roomError({response:{data:{error}}}, 'Try again')
  expect(message('ROOM_FULL')).toContain('seat opens')
  expect(message('GAME_ALREADY_STARTED')).toContain('next room code')
  expect(message('TOO_MANY_REQUESTS')).toContain('minute')
  expect(message('BUSY')).toContain('starting')
})

it('keeps unexpected response details out of the form', () => {
  expect(roomError({response:{data:{message:'internal',error:'OTHER'}}}, 'Try again')).toBe('Try again')
  expect(roomError(new Error('offline'), 'Check connection')).toBe('Check connection')
})
