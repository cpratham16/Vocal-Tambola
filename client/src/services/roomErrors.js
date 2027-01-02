const messages = new Map([
  ['ROOM_FULL', 'This room is full. Try again when a seat opens.'],
  ['ROOM_NOT_FOUND', 'No room matches this code. Check the code with your host.'],
  ['INVALID_CODE', 'Check the six-character room code with your host.'],
  ['ROOM_EXPIRED', 'This room has expired. Ask the host for a new code.'],
  ['GAME_ALREADY_STARTED', 'This game has already started. Ask the host for the next room code.'],
  ['ROOM_CAPACITY', 'All rooms are in use. Try creating a room later.'],
  ['DRAINING', 'Rooms are temporarily closed for maintenance. Try again later.'],
  ['NOT_READY', 'The server is starting up. Try again in a moment.'],
  ['BUSY', 'The server is busy. Wait a moment and try starting the game again.'],
  ['TOO_MANY_REQUESTS', 'There have been too many requests. Wait a minute and try again.'],
  ['NOT_ENOUGH_PLAYERS', 'Wait for another player to join before starting.'],
  ['NOT_HOST', 'Only the host can start this game.'],
  ['ALREADY_STARTED', 'The game is already starting.'],
  ['INVALID_VOCABULARY', 'Check the number of rows, word lengths and duplicate clues in your list.'],
  ['INVALID_INPUT', 'Check your name and room settings.'],
])

export function roomError(error, fallback) {
  return messages.get(error?.response?.data?.error) ?? fallback
}
