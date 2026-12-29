import api from './api'

export const roomService = {
    /**
     * Create a new room as host
     * @param {object} payload - { hostDisplayName, maxPlayers, difficulty, questionCount, timePerQuestion, questionType }
     */
    createRoom: (payload) => api.post('/rooms', payload).then((r) => r.data),

    /**
     * Join an existing room
     * @param {string} code - 6-char room code
     * @param {string} displayName - player display name
     */
    joinRoom: (code, displayName) =>
        api.post(`/rooms/${code}/join`, { displayName }).then((r) => r.data),

    /**
     * Get room state + player list
     * @param {string} code
     */
    getRoom: (code) => api.get(`/rooms/${code}`).then((r) => r.data),

    /**
     * Kick a player (host only)
     * @param {string} code
     * @param {string} playerId
     */
    kickPlayer: (code, playerId) =>
        api.delete(`/rooms/${code}/players/${playerId}`).then((r) => r.data),

    /**
     * Start the game (host only)
     * @param {string} code
     */
    leave: (code) => api.post(`/rooms/${code}/leave`),
    startGame: (code) => api.post(`/rooms/${code}/start`).then((r) => r.data),
}
