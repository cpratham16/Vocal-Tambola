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
