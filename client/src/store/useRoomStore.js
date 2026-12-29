import { create } from 'zustand'

export const useRoomStore = create((set) => ({
    roomCode: null,
    players: [],
    isHost: false,
    config: {
        difficulty: 'MEDIUM',
        questionCount: 20,
        timePerQuestion: 20,
        questionType: 'MIXED',
        maxPlayers: 30,
    },
    status: 'LOBBY',

    setRoom: (room) => set({
        roomCode: room.roomCode,
        players: room.players || [],
        isHost: room.isHost ?? false,
        config: {
            difficulty: room.difficulty,
            questionCount: room.questionCount,
            timePerQuestion: room.timePerQuestion,
            questionType: room.questionType,
            maxPlayers: room.maxPlayers,
        },
        failure: room.failure,
        status: room.status || 'LOBBY',
    }),

    addPlayer: (player) => set((state) => ({
        players: [...state.players.filter((p) => p.playerId !== player.playerId), player],
    })),

    removePlayer: (playerId) => set((state) => ({
        players: state.players.filter((p) => p.playerId !== playerId),
    })),

    setStatus: (status) => set({ status }),

    reset: () => set({
        roomCode: null,
        players: [],
        isHost: false,
        status: 'LOBBY',
    }),
}))
