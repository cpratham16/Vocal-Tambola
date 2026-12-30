import { readFileSync } from 'node:fs'
import { expect, it } from 'vitest'
import { createSchema, joinSchema } from './roomContract'
import { useRoomStore } from '../store/useRoomStore'

const fixture = JSON.parse(readFileSync('../server/src/test/resources/room-contract.json', 'utf8'))

it('uses the same create request and lobby response as Spring', () => {
  const request = createSchema.parse(fixture.request)
  expect(request).toEqual(fixture.request)
  useRoomStore.getState().setRoom(fixture.room)
  const { players, config, roomCode } = useRoomStore.getState()
  expect({ ...config, hostDisplayName: players[0].displayName }).toEqual(request)
  expect(players[0].isHost).toBe(true)
  expect(joinSchema.parse({roomCode: roomCode.toLowerCase(), displayName: ' Guest '}))
    .toEqual({roomCode, displayName: 'Guest'})
  expect(createSchema.safeParse({ ...request, questionCount: 13 }).success).toBe(false)
})
