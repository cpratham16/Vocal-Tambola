import { useEffect } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import GridCell from '../components/GridCell'
import CountdownTimer from '../components/CountdownTimer'
import QuestionBanner from '../components/QuestionBanner'
import { useGameStore } from '../store/useGameStore'
import { useAuthStore } from '../store/useAuthStore'
import { wsService } from '../services/wsService'

export default function GamePage() {
    const { code } = useParams()
    const navigate = useNavigate()
    const { token, playerId } = useAuthStore()
    const {
        grid, gridCols,
        phase, currentRound, totalRounds,
        currentQuestion, timerRemaining, timerTotal,
        selectedWord, usedWords, nextRoundIn,
        scores,
        selectWord,
    } = useGameStore()

    useEffect(() => {
        if (!token) navigate('/')
    }, [token])

    function handleCellClick(word) {
        if (phase !== 'ROUND_ACTIVE' || usedWords.includes(word)) return
        selectWord(word)
        wsService.sendAnswer(code, playerId, word)
    }

    function getCellState(word) {
        if (usedWords.includes(word)) return 'crossed'
        if (phase === 'ROUND_ACTIVE' || phase === 'COUNTDOWN') {
            if (word === selectedWord) return 'selected'
            return 'idle'
        }
        if (phase === 'ROUND_END' || phase === 'NEXT_ROUND') {
            if (word === selectedWord) return 'locked'
            return 'idle'
        }
        return 'idle'
    }

    const myScore = scores.find(s => s.playerId === playerId)?.totalScore ?? 0

    return (
        <div className="min-h-screen bg-paper flex flex-col max-w-lg mx-auto px-4 py-4">
            {/* Header bar */}
            <div className="flex items-center justify-between mb-3">
                <span className="font-mono text-sm text-ink-muted">
                    Round {currentRound}/{totalRounds}
                </span>
                <span className="font-mono text-sm font-medium text-ink">
                    Score: <span className="text-coral">{myScore}</span>
                </span>
            </div>

            {/* Timer */}
            <CountdownTimer remaining={timerRemaining} total={timerTotal} />

            {/* Countdown phase */}
            {phase === 'COUNTDOWN' && (
                <motion.div
                    initial={{ opacity: 0 }}
                    animate={{ opacity: 1 }}
                    className="flex-1 flex items-center justify-center"
                >
                    <div className="text-center">
                        <p className="font-display font-extrabold text-6xl text-ink animate-pulse">Get Ready!</p>
                        <p className="font-mono text-ink-muted mt-3 text-sm">Game starting...</p>
                    </div>
                </motion.div>
            )}

            {(phase === 'ROUND_ACTIVE' || phase === 'ROUND_END' || phase === 'NEXT_ROUND') && currentQuestion && (
                <>
                    {/* Question */}
                    <div className="my-4">
                        <QuestionBanner
                            clueType={currentQuestion.clueType}
                            clueWord={currentQuestion.clueWord}
                            round={currentRound}
                            total={totalRounds}
                        />
                    </div>

                    {/* Next Round Countdown Overlay */}
                    <AnimatePresence>
                        {phase === 'NEXT_ROUND' && (
                            <motion.div
                                initial={{ opacity: 0, y: 8 }}
                                animate={{ opacity: 1, y: 0 }}
                                exit={{ opacity: 0 }}
                                className="mb-3 bg-ink-blue border-3 border-ink rounded-lg p-3 text-center"
                            >
                                <p className="font-mono text-xs text-paper/60 mb-1">Next round in</p>
                                <p className="font-display font-extrabold text-3xl text-yellow">
                                    {nextRoundIn}
                                </p>
                            </motion.div>
                        )}
                    </AnimatePresence>

                    {/* Word Grid */}
                    <div
                        className="flex-1"
                        style={{
                            display: 'grid',
                            gridTemplateColumns: `repeat(${gridCols}, 1fr)`,
                            gap: '6px',
                        }}
                    >
                        {grid.flat().map((word, i) => (
                            <GridCell
                                key={`${word}-${i}`}
                                word={word}
                                state={getCellState(word)}
                                onSelect={() => handleCellClick(word)}
                                disabled={phase !== 'ROUND_ACTIVE' || usedWords.includes(word)}
                            />
                        ))}
                    </div>
                </>
            )}
        </div>
    )
}
