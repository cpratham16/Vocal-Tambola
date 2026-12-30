import { useState } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { motion } from 'framer-motion'
import { Copy, Crown, LogOut, Users, Zap } from 'lucide-react'
import { toast } from 'sonner'
import Button from '../components/Button'
import { useRoomStore } from '../store/useRoomStore'
import { useAuthStore } from '../store/useAuthStore'
import { roomService } from '../services/roomService'
import { useGameStore } from '../store/useGameStore'

export default function LobbyPage() {
    const { code } = useParams()
    const navigate = useNavigate()
    const { players, isHost, config, status, failure, removePlayer } = useRoomStore()
    const { playerId, clearAuth } = useAuthStore()
    const connected = useGameStore(s => s.connected)
    const [starting, setStarting] = useState(false)
    const preparing = starting || status === 'PREPARING'

    async function copyCode() {
        try {
            await navigator.clipboard.writeText(code)
            toast.success('Room code copied!')
        } catch {
            toast.error('Copy failed. Select the room code to copy it manually.')
        }
    }

    async function handleKick(pid) {
        try {
            await roomService.kickPlayer(code, pid)
            removePlayer(pid)
        } catch {
            toast.error('Could not kick player')
        }
    }

    async function handleStart() {
        try {
            setStarting(true)
            await roomService.startGame(code)
            useRoomStore.getState().setStatus('PREPARING')
        } catch (err) {
            toast.error(err.response?.data?.message || 'Cannot start game')
        } finally {
            setStarting(false)
        }
    }

    async function handleLeave() {
        try {
            await roomService.leave(code)
            clearAuth()
            navigate('/')
        } catch { toast.error('Could not leave. Please try again.') }
    }

    return (
        <main className="min-h-screen bg-paper px-4 py-8 max-w-lg mx-auto">
            {/* Header */}
            <div className="flex items-center justify-between mb-6">
                <h1 className="font-display font-extrabold text-2xl text-ink">Lobby</h1>
                <button onClick={handleLeave} className="flex items-center gap-1 font-mono text-xs text-ink-muted min-h-12 hover:text-red-800 transition-colors">
                    <LogOut size={14} /> Leave
                </button>
            </div>

            {/* Room Code */}
            <motion.div
                initial={{ y: 10 }}
                animate={{ y: 0 }}
                className="bg-white border-3 border-ink rounded-xl p-5 mb-5"
            >
                <p className="font-mono text-xs text-ink-muted uppercase tracking-widest mb-2">Room Code</p>
                <div className="flex items-center justify-between">
                    <span className="font-mono text-3xl sm:text-4xl font-medium tracking-widest text-ink">{code}</span>
                    <button aria-label="Copy room code" onClick={copyCode} className="min-h-12 min-w-12 p-2 border-2 border-rule rounded-md hover:border-ink transition-colors">
                        <Copy size={18} className="text-ink" />
                    </button>
                </div>
            </motion.div>

            {/* Config Summary */}
            <div className="grid grid-cols-3 gap-1 sm:gap-2 mb-5">
                {[
                    { label: 'Difficulty', value: config.difficulty },
                    { label: 'Questions', value: config.questionCount },
                    { label: 'Timer', value: `${config.timePerQuestion}s` },
                ].map((item) => (
                    <div key={item.label} className="bg-white border-2 border-rule rounded-lg py-3 px-1 text-center">
                        <p className="font-mono text-xs text-ink-muted uppercase">{item.label}</p>
                        <p className="font-display font-bold text-sm sm:text-lg text-ink">{item.value}</p>
                    </div>
                ))}
            </div>

            {/* Player List */}
            <div className="bg-white border-3 border-ink rounded-xl overflow-hidden mb-5">
                <div className="flex items-center gap-2 px-4 py-3 border-b-2 border-rule">
                    <Users size={16} className="text-ink" />
                    <span className="font-mono text-sm font-medium">{players.length} / {config.maxPlayers} players</span>
                </div>
                <ul aria-label="Players" className="max-h-[45vh] overflow-y-auto">
                    {players.map((p, i) => (
                        <motion.li
                            key={p.playerId}
                            initial={{ x: -8 }}
                            animate={{ x: 0 }}
                            transition={{ delay: i * 0.04 }}
                            className={`flex items-center justify-between px-4 py-3 border-b border-rule last:border-0
                ${p.playerId === playerId ? 'border-l-[3px] border-l-coral' : ''}`}
                        >
                            <div className="flex items-center gap-3 min-w-0">
                                <div className="w-8 h-8 shrink-0 rounded-full bg-ink-blue flex items-center justify-center">
                                    <span className="font-display font-bold text-sm text-paper">
                                        {p.displayName?.[0]?.toUpperCase()}
                                    </span>
                                </div>
                                <span className="font-body text-sm font-medium">
                                    {p.displayName}
                                    {p.playerId === playerId && <span className="font-mono text-xs text-ink-muted ml-1">(you)</span>}
                                </span>
                            </div>
                            <div className="flex items-center gap-2">
                                {p.isHost && <Crown size={14} className="text-yellow" />}
                                {isHost && !p.isHost && p.playerId !== playerId && (
                                    <button
                                        aria-label={`Remove ${p.displayName}`} onClick={() => handleKick(p.playerId)}
                                        className="font-mono text-sm text-red-800 hover:underline min-h-12"
                                    >
                                        Remove
                                    </button>
                                )}
                            </div>
                        </motion.li>
                    ))}
                    {players.length === 0 && (
                        <li className="px-4 py-6 text-center font-mono text-sm text-ink-muted">
                            Waiting for players...
                        </li>
                    )}
                </ul>
            </div>

            {failure && !preparing && <p role="alert">Game interrupted. The host can start a new match.</p>}
            {preparing && <p role="status">Preparing the board…</p>}
            {isHost ? (
                <Button
                    size="lg"
                    onClick={handleStart}
                    disabled={!connected || preparing || players.length < 2}
                >
                    <Zap size={18} />
                    {players.length < 2 ? 'Need at least 2 players' : 'Start Game'}
                </Button>
            ) : (
                <div className="text-center font-mono text-sm text-ink-muted animate-pulse">
                    Waiting for host to start the game...
                </div>
            )}
        </main>
    )
}
