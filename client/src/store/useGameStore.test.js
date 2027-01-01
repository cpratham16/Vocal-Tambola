import { it, expect, beforeEach } from 'vitest'
import { useGameStore as game } from './useGameStore'

beforeEach(() => game.getState().reset())
const round = {
  sessionId: 'test', revision: 3, phase: 'ROUND_ACTIVE',
  currentRound: 2, deadline: 30000, serverTime: 25000,
}

it('discards delayed responses and clears an acknowledged pending selection', () => {
  game.setState({ pending: { sessionId: 'test', round: 2, cellIndex: 0 } })
  game.getState().snapshot(round)
  expect(game.getState().pending.cellIndex).toBe(0)
  game.getState().snapshot({ ...round, myCell: 0 })
  expect(game.getState().pending).toBeNull()
  game.getState().snapshot({ ...round, revision: 2, currentRound: 1 })
  expect(game.getState().state.myCell).toBe(0)
})

it('never carries the previous selection to a new round or a replay', () => {
  game.getState().snapshot({ ...round, myCell: 0 })
  game.getState().snapshot({ ...round, revision: 4, currentRound: 3 })
  expect(game.getState().state.myCell).toBeUndefined()
  game.getState().reset()
  expect(game.getState().state).toBeNull()
})

const phase = { sessionId: 'test', revision: 4, event: 'ROUND_END', currentRound: 2,
  deadline: 32000, serverTime: 30000, currentQuestion: { clueType: 'SYNONYM', clueWord: 'small' } }

it('applies consecutive phases without carrying a private selection to the next clue', () => {
  game.getState().snapshot({ ...round, myCell: 0 })
  expect(game.getState().applyPhase(phase)).toBe(true)
  expect(game.getState().state.myCell).toBe(0)
  expect(game.getState().applyPhase({ ...phase, event: 'ROUND_ACTIVE', revision: 5, currentRound: 3 })).toBe(true)
  expect(game.getState().state.myCell).toBeUndefined()
  expect(game.getState().applyPhase(phase)).toBe(true)
  expect(game.getState().state.currentRound).toBe(3)
})

it('requests reconciliation for missing, foreign, incomplete or final events', () => {
  game.getState().snapshot(round)
  for (const patch of [{ revision: 5 }, { sessionId: 'other' }, { currentRound: 3 },
    { currentQuestion: null }, { deadline: null }, { event: 'GAME_END' }]) {
    expect(game.getState().applyPhase({ ...phase, ...patch })).toBe(false)
  }
  expect(game.getState().state.revision).toBe(3)
})

it('keeps the matching private receipt even if an earlier snapshot arrives late', () => {
  game.getState().snapshot(round)
  game.setState({ pending: { sessionId: 'test', round: 2, commandId: 'mine', cellIndex: 0 } })
  expect(game.getState().confirm('other')).toBe(false)
  expect(game.getState().confirm('mine')).toBe(true)
  game.getState().snapshot(round)
  expect(game.getState().pending).toBeNull()
  expect(game.getState().state.myCell).toBe(0)
})

it('uses a complete countdown board once and reconciles malformed or late starts', () => {
  const data = { event: 'GAME_STARTING', phase: 'COUNTDOWN', sessionId: 'match', revision: 1,
    currentRound: 0, totalRounds: 10, totalSec: 10, deadline: 9000, serverTime: 4000,
    grid: Array.from({ length: 4 }, () => Array(5).fill('word')) }
  expect(game.getState().applyCountdown({ ...data, grid: [] })).toBe(false)
  expect(game.getState().applyCountdown(data)).toBe(true)
  expect(game.getState().state.grid).toEqual(data.grid)
  expect(game.getState().applyCountdown(data)).toBe(false)
})
