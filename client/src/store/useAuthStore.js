import { create } from 'zustand'

export const useAuthStore = create((set) => ({
    token: localStorage.getItem('wb_token') || null,
    playerId: localStorage.getItem('wb_playerId') || null,
    displayName: localStorage.getItem('wb_displayName') || null,
    isHost: JSON.parse(localStorage.getItem('wb_isHost') || 'false'),

    setAuth: ({ token, playerId, displayName, isHost }) => {
        localStorage.setItem('wb_token', token)
        localStorage.setItem('wb_playerId', playerId)
        localStorage.setItem('wb_displayName', displayName || '')
        localStorage.setItem('wb_isHost', JSON.stringify(isHost || false))
        set({ token, playerId, displayName, isHost: isHost || false })
    },

    clearAuth: () => {
        localStorage.removeItem('wb_token')
        localStorage.removeItem('wb_playerId')
        localStorage.removeItem('wb_displayName')
        localStorage.removeItem('wb_isHost')
        set({ token: null, playerId: null, displayName: null, isHost: false })
    },
}))
