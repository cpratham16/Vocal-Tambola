import { create } from 'zustand'

export const useGameStore = create((set, get) => ({
    sessionId: null,
    grid: [],
    gridRows: 0,
    gridCols: 0,
    questions: [],
    currentRound: 0,
    totalRounds: 0,
    phase: 'IDLE', // IDLE | COUNTDOWN | ROUND_ACTIVE | ROUND_END | NEXT_ROUND | GAME_END
    currentQuestion: null,
    timerRemaining: 0,
    timerTotal: 0,
    selectedWord: null,
    hasAnsweredThisRound: false,
    usedWords: [],
    nextRoundIn: 0,
    myScore: 0,
    scores: [],
    revealData: [],

    setGrid: (sessionId, grid, rows, cols, total) => set({
        sessionId,
        grid,
        gridRows: rows,
        gridCols: cols,
        totalRounds: total,
        phase: 'COUNTDOWN',
        myScore: 0,
        scores: [],
        usedWords: [],
        nextRoundIn: 0,
    }),

    startRound: (round, question, totalSec) => set({
        currentRound: round,
        currentQuestion: question,
        timerRemaining: totalSec,
        timerTotal: totalSec,
        phase: 'ROUND_ACTIVE',
        selectedWord: null,
        hasAnsweredThisRound: false,
        nextRoundIn: 0,
    }),

    selectWord: (word) => {
        set({ selectedWord: word, hasAnsweredThisRound: true })
    },

    tickTimer: (remaining) => set({ timerRemaining: remaining }),

    applyRoundEnd: (payload) => set((state) => ({
        phase: 'ROUND_END',
        scores: payload.roundResults || state.scores,
        myScore: payload.roundResults?.find(r => r.playerId === get().myPlayerId)?.totalScore ?? state.myScore,
        usedWords: state.selectedWord && !state.usedWords.includes(state.selectedWord)
            ? [...state.usedWords, state.selectedWord]
            : state.usedWords,
    })),

    setNextRoundCountdown: (nextRoundIn) => set({
        phase: 'NEXT_ROUND',
        nextRoundIn,
    }),

    applyGameEnd: (payload) => set({
        phase: 'GAME_END',
        scores: payload.scores,
        revealData: payload.revealData,
    }),

    setPhase: (phase) => set({ phase }),

    reset: () => set({
        sessionId: null,
        grid: [],
        gridRows: 0,
        gridCols: 0,
        questions: [],
        currentRound: 0,
        totalRounds: 0,
        phase: 'IDLE',
        currentQuestion: null,
        timerRemaining: 0,
        timerTotal: 0,
        selectedWord: null,
        hasAnsweredThisRound: false,
        usedWords: [],
        nextRoundIn: 0,
        myScore: 0,
        scores: [],
        revealData: [],
    }),
}))
