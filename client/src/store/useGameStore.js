import { create } from 'zustand'

const initial = { state: null, results: null, connected: false, pending: null, syncError: false }
export const useGameStore = create((set, get) => ({
  ...initial,
  snapshot: data => {
    const previous = get().state
    if (previous?.sessionId === data.sessionId && previous.revision > data.revision) return
    const cmd = get().pending
    const pending = cmd && cmd.sessionId === data.sessionId && cmd.round === data.currentRound &&
      data.phase === 'ROUND_ACTIVE' && data.myCell == null ? cmd : null
    // An in-flight read may predate a receipt at the same revision. A saved choice is immutable.
    const sameRound = previous?.sessionId === data.sessionId && previous.currentRound === data.currentRound
    const myCell = data.myCell ?? (sameRound ? previous.myCell : undefined)
    set({ state: { ...data, myCell, localDeadline: Date.now() + data.deadline - data.serverTime }, pending })
  },
  applyCountdown: event => {
    if (get().state || event.event !== 'GAME_STARTING' || event.phase !== 'COUNTDOWN' ||
        !event.sessionId || event.revision !== 1 || event.currentRound !== 0 ||
        !Number.isFinite(event.deadline) || !Number.isFinite(event.serverTime) ||
        ![10, 15, 20, 25].includes(event.totalSec) ||
        ![10, 15, 20, 25, 30].includes(event.totalRounds)) return false
    const [rows, cols] = event.totalRounds <= 15 ? [4, 5] : event.totalRounds === 20 ? [5, 6] : [6, 6]
    if (!Array.isArray(event.grid) || event.grid.length !== rows ||
        !event.grid.every(row => Array.isArray(row) && row.length === cols &&
          row.every(word => typeof word === 'string' && word))) return false
    get().snapshot(event)
    return true
  },
  applyPhase: event => {
    const { state } = get()
    if (!state || event.sessionId !== state.sessionId || !Number.isInteger(event.revision)) return false
    if (!['ROUND_ACTIVE', 'ROUND_END'].includes(event.event)) return false
    if (event.revision <= state.revision) return true
    const opening = event.event === 'ROUND_ACTIVE' && ['COUNTDOWN', 'ROUND_END'].includes(state.phase)
    const closing = event.event === 'ROUND_END' && state.phase === 'ROUND_ACTIVE'
    if ((!opening && !closing) || event.revision !== state.revision + 1 ||
        event.currentRound !== state.currentRound + (opening ? 1 : 0) ||
        !Number.isFinite(event.deadline) || !Number.isFinite(event.serverTime) ||
        !event.currentQuestion?.clueWord || !event.currentQuestion?.clueType) return false
    const { revision, currentRound, deadline, serverTime, currentQuestion } = event
    get().snapshot({ ...state, phase: event.event, revision, currentRound, deadline, serverTime,
      currentQuestion, myCell: opening ? undefined : state.myCell })
    return true
  },
  confirm: commandId => {
    const { pending, state } = get()
    if (!state || !pending || pending.commandId !== commandId || pending.sessionId !== state.sessionId ||
        pending.round !== state.currentRound || state.phase !== 'ROUND_ACTIVE') return false
    set({ state: { ...state, myCell: pending.cellIndex }, pending: null })
    return true
  },
  reset: () => set(initial),
}))
