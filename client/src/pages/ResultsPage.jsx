import { useNavigate, useParams } from 'react-router-dom'
import { motion } from 'framer-motion'
import { Trophy, Crown, BookOpen } from 'lucide-react'
import { useState } from 'react'
import { useGameStore } from '../store/useGameStore'
import { useAuthStore } from '../store/useAuthStore'
import { useRoomStore } from '../store/useRoomStore'
import Button from '../components/Button'

const revealStateStyle = {
    correct: 'bg-teal border-ink text-white',
    wrong: 'bg-coral border-ink text-white',
    missed: 'bg-paper border-rule text-ink-muted',
    distractor: 'bg-white border-rule text-ink',
}

export default function ResultsPage() {
    const navigate = useNavigate()
    const { code } = useParams()
    const { scores, revealData, grid, gridCols } = useGameStore()
    const { playerId } = useAuthStore()
    const { reset: resetRoom } = useRoomStore()
    const [selectedWord, setSelectedWord] = useState(null)

    const revealMap = {}
    revealData.forEach((r) => {
        const key = r.word
        revealMap[key] = r
    })

    function getRevealState(word) {
        const info = revealMap[word]
        if (!info) return 'distractor'
        if (info.wasAnswer) {
            // Did current player pick it?
            // We don't have that info here granularly, just mark as missed (amber)
            return 'missed'
        }
        return 'distractor'
    }

    function handlePlayAgain() {
        navigate('/')
        resetRoom()
    }

    const top3 = scores.slice(0, 3)
    const selectedInfo = selectedWord ? revealMap[selectedWord] : null

    return (
        <div className="min-h-screen bg-paper px-4 py-8 max-w-lg mx-auto">
            {/* Title */}
            <motion.div
                initial={{ opacity: 0, y: -10 }}
                animate={{ opacity: 1, y: 0 }}
                className="text-center mb-6"
            >
                <h1 className="font-display font-extrabold text-4xl text-ink mb-1">Results</h1>
                <p className="font-mono text-xs text-ink-muted tracking-wide uppercase">Room {code}</p>
            </motion.div>

            {/* Podium (top 3) */}
            {top3.length > 0 && (
                <div className="flex items-end gap-3 justify-center mb-6">
                    {/* 2nd */}
                    {top3[1] && (
                        <motion.div initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.1 }}
                            className="flex-1 bg-white border-2 border-rule rounded-xl p-4 text-center">
                            <p className="font-mono text-xs text-ink-muted">#2</p>
                            <div className="w-10 h-10 rounded-full bg-ink-blue flex items-center justify-center mx-auto my-2">
                                <span className="font-display font-bold text-paper">{top3[1].displayName?.[0]}</span>
                            </div>
                            <p className="font-body text-sm font-medium truncate">{top3[1].displayName}</p>
                            <p className="font-mono text-sm font-bold text-ink mt-1">{top3[1].totalScore}</p>
                        </motion.div>
                    )}

                    {/* 1st */}
                    {top3[0] && (
                        <motion.div initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }}
                            className="flex-1 bg-yellow border-3 border-ink rounded-xl p-4 text-center">
                            <Crown size={20} className="mx-auto mb-1" />
                            <div className="w-12 h-12 rounded-full bg-ink-blue flex items-center justify-center mx-auto my-2">
                                <span className="font-display font-bold text-lg text-paper">{top3[0].displayName?.[0]}</span>
                            </div>
                            <p className="font-body text-sm font-bold truncate">{top3[0].displayName}</p>
                            <p className="font-mono text-lg font-bold text-ink mt-1">{top3[0].totalScore}</p>
                            {top3[0].bingoAchieved && <p className="font-mono text-xs text-ink mt-1">🎯 Bingo!</p>}
                        </motion.div>
                    )}

                    {/* 3rd */}
                    {top3[2] && (
                        <motion.div initial={{ opacity: 0, y: 20 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.2 }}
                            className="flex-1 bg-white border-2 border-rule rounded-xl p-4 text-center">
                            <p className="font-mono text-xs text-ink-muted">#3</p>
                            <div className="w-10 h-10 rounded-full bg-ink-blue flex items-center justify-center mx-auto my-2">
                                <span className="font-display font-bold text-paper">{top3[2].displayName?.[0]}</span>
                            </div>
                            <p className="font-body text-sm font-medium truncate">{top3[2].displayName}</p>
                            <p className="font-mono text-sm font-bold text-ink mt-1">{top3[2].totalScore}</p>
                        </motion.div>
                    )}
                </div>
            )}

            {/* Full Scoreboard */}
            <div className="bg-white border-3 border-ink rounded-xl overflow-hidden mb-5">
                <div className="flex items-center gap-2 px-4 py-3 border-b-2 border-rule">
                    <Trophy size={16} />
                    <span className="font-mono text-sm font-medium">Full Scoreboard</span>
                </div>
                <ul>
                    {scores.map((s, i) => (
                        <li
                            key={s.playerId}
                            className={`flex items-center justify-between px-4 py-3 border-b border-rule last:border-0
                ${s.playerId === playerId ? 'border-l-[3px] border-l-coral' : ''}`}
                        >
                            <div className="flex items-center gap-3">
                                <span className="font-mono text-sm text-ink-muted w-5">{i + 1}</span>
                                <div className="w-8 h-8 rounded-full bg-ink-blue flex items-center justify-center">
                                    <span className="font-display font-bold text-sm text-paper">{s.displayName?.[0]}</span>
                                </div>
                                <div>
                                    <p className="font-body text-sm font-medium">{s.displayName}</p>
                                    <p className="font-mono text-xs text-ink-muted">
                                        {s.correctCount} correct · streak {s.maxStreak}
                                        {s.bingoAchieved && ' · 🎯'}
                                    </p>
                                </div>
                            </div>
                            <span className="font-mono font-bold text-base">{s.totalScore}</span>
                        </li>
                    ))}
                </ul>
            </div>

            {/* Reveal Grid */}
            {grid.length > 0 && (
                <div className="mb-5">
                    <div className="flex items-center gap-2 mb-3">
                        <BookOpen size={16} />
                        <span className="font-mono text-sm font-medium">Word Reveal</span>
                        <span className="font-mono text-xs text-ink-muted">(tap a word)</span>
                    </div>
                    <div
                        style={{ display: 'grid', gridTemplateColumns: `repeat(${gridCols}, 1fr)`, gap: '6px' }}
                    >
                        {grid.flat().map((word, i) => {
                            const state = getRevealState(word)
                            return (
                                <button
                                    key={`${word}-${i}`}
                                    onClick={() => setSelectedWord(selectedWord === word ? null : word)}
                                    className={`font-mono text-xs rounded-md min-h-[40px] px-1 py-2 text-center border-2
                    transition-all ${revealStateStyle[state] || 'bg-white border-rule text-ink'}
                    ${selectedWord === word ? 'ring-2 ring-ink' : ''}`}
                                >
                                    {word}
                                </button>
                            )
                        })}
                    </div>

                    {/* Definition card */}
                    {selectedInfo && (
                        <motion.div
                            initial={{ opacity: 0, y: 8 }}
                            animate={{ opacity: 1, y: 0 }}
                            className="mt-3 bg-ink-blue border-3 border-ink rounded-xl p-4"
                        >
                            <p className="font-display font-bold text-xl text-paper mb-1">{selectedWord}</p>
                            <p className="font-body text-sm text-paper/80 mb-2">{selectedInfo.definition}</p>
                            <p className="font-mono text-xs text-paper/60 italic">"{selectedInfo.example}"</p>
                        </motion.div>
                    )}
                </div>
            )}

            <Button size="lg" variant="ghost" onClick={handlePlayAgain}>
                Play Again
            </Button>
        </div>
    )
}
