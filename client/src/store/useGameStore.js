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
    set({ state: { ...data, localDeadline: Date.now() + data.deadline - data.serverTime }, pending })
  },
  reset: () => set(initial),
}))
