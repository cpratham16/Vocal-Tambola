import { create } from 'zustand'

const empty = { token: null, playerId: null, roomCode: null, displayName: '', isHost: false }
const key = 'wordbingo.member'
function read() {
  try { return JSON.parse(sessionStorage.getItem(key)) || empty }
  catch { return empty }
}

export const useAuthStore = create(set => ({
  ...read(),
  setAuth: member => {
    sessionStorage.setItem(key, JSON.stringify(member))
    set(member)
  },
  clearAuth: () => {
    sessionStorage.removeItem(key)
    set(empty)
  },
}))
