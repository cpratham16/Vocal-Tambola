import { it, expect } from 'vitest'
import { useRoomStore } from './useRoomStore'

it('deduplicates roster events and removes departed members', () => {
  const room = useRoomStore.getState()
  const player = { playerId: 'one', displayName: 'Guest' }
  room.addPlayer(player)
  room.addPlayer(player)
  expect(useRoomStore.getState().players).toEqual([player])
  room.removePlayer(player.playerId)
  expect(useRoomStore.getState().players).toEqual([])
})
