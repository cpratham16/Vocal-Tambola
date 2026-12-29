import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { motion } from 'framer-motion'
import { ArrowRight, Hash } from 'lucide-react'
import { toast } from 'sonner'
import Button from '../components/Button'
import { roomService } from '../services/roomService'
import { useAuthStore } from '../store/useAuthStore'
import { useRoomStore } from '../store/useRoomStore'

const createSchema = z.object({
    hostDisplayName: z.string().trim().min(2, 'Min 2 chars').max(20, 'Max 20 chars'),
    maxPlayers: z.coerce.number(),
    difficulty: z.enum(['EASY', 'MEDIUM', 'HARD']),
    questionCount: z.coerce.number(),
    timePerQuestion: z.coerce.number(),
    questionType: z.enum(['SYNONYM', 'ANTONYM', 'MIXED']),
})

const joinSchema = z.object({
    roomCode: z.string().trim().toUpperCase().regex(/^[A-HJ-NP-Z2-9]{6}$/, 'Use a 6-character room code'),
    displayName: z.string().trim().min(2, 'Min 2 chars').max(20, 'Max 20 chars'),
})

const inputCls = 'bg-white border-2 border-rule focus:border-ink h-12 px-4 rounded-md font-body text-base placeholder:text-ink-muted outline-none transition-colors w-full'
const labelCls = 'font-mono text-xs font-medium tracking-wide text-ink-muted uppercase mb-1 block'
const selectCls = `${inputCls} cursor-pointer`

export default function HomePage() {
    const navigate = useNavigate()
    const setAuth = useAuthStore((s) => s.setAuth)
    const setRoom = useRoomStore((s) => s.setRoom)
    const [activeTab, setActiveTab] = useState('create')
    const [loading, setLoading] = useState(false)

    const createForm = useForm({
        resolver: zodResolver(createSchema),
        defaultValues: {
            hostDisplayName: '',
            maxPlayers: 30,
            difficulty: 'MEDIUM',
            questionCount: 20,
            timePerQuestion: 20,
            questionType: 'MIXED',
        },
    })

    const joinForm = useForm({
        resolver: zodResolver(joinSchema),
        defaultValues: { roomCode: '', displayName: '' },
    })

    async function onCreateRoom(data) {
        try {
            setLoading(true)
            const res = await roomService.createRoom(data)
            setAuth({ roomCode: res.roomCode, token: res.token, playerId: res.playerId, displayName: data.hostDisplayName, isHost: true })
            const room = await roomService.getRoom(res.roomCode)
            setRoom({ ...room, isHost: true })
            navigate(`/room/${res.roomCode}/lobby`)
        } catch (err) {
            toast.error(err.response?.data?.message || 'Failed to create room')
        } finally {
            setLoading(false)
        }
    }

    async function onJoinRoom(data) {
        try {
            setLoading(true)
            const code = data.roomCode.toUpperCase()
            const res = await roomService.joinRoom(code, data.displayName)
            setAuth({ roomCode: code, token: res.token, playerId: res.playerId, displayName: data.displayName, isHost: false })
            const room = await roomService.getRoom(code)
            setRoom({ ...room, isHost: false })
            navigate(`/room/${code}/lobby`)
        } catch (err) {
            toast.error(err.response?.data?.message || 'Failed to join room')
        } finally {
            setLoading(false)
        }
    }

    return (
        <main className="min-h-screen bg-paper flex flex-col items-center justify-center px-4 py-12">
            {/* Header */}
            <motion.div
                initial={{ opacity: 0, y: -12 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.3 }}
                className="text-center mb-10"
            >
                <h1 className="font-display font-extrabold text-5xl tracking-tight text-ink">
                    WordBingo
                </h1>
                <p className="font-body text-ink-muted mt-2 text-base">
                    Real-time vocabulary game · Synonyms & Antonyms
                </p>
                <p className="font-mono text-xs tracking-widest text-ink-muted mt-2 uppercase">
                    Easy · Medium · Hard
                </p>
            </motion.div>

            {/* Card */}
            <motion.div
                initial={{ opacity: 0, y: 16 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.35, delay: 0.1 }}
                className="bg-white border-3 border-ink rounded-xl w-full max-w-md shadow-none"
            >
                {/* Tabs */}
                <div className="flex border-b-3 border-ink">
                    {['create', 'join'].map((tab) => (
                        <button
                            key={tab} aria-pressed={activeTab === tab}
                            onClick={() => setActiveTab(tab)}
                            className={`flex-1 py-3 font-mono text-sm font-medium uppercase tracking-wide transition-colors
                ${activeTab === tab ? 'bg-ink text-paper' : 'bg-white text-ink-muted hover:text-ink'}`}
                        >
                            {tab === 'create' ? 'Create Room' : 'Join Room'}
                        </button>
                    ))}
                </div>

                <div className="p-6">
                    {activeTab === 'create' ? (
                        <form key="create" onSubmit={createForm.handleSubmit(onCreateRoom)} className="space-y-4">
                            <div>
                                <label htmlFor="hostDisplayName" className={labelCls}>Your Name</label>
                                <input id="hostDisplayName" {...createForm.register('hostDisplayName')} placeholder="e.g. Rohan" className={inputCls} />
                                {createForm.formState.errors.hostDisplayName && (
                                    <p role="alert" className="text-red-800 font-mono text-xs mt-1">{createForm.formState.errors.hostDisplayName.message}</p>
                                )}
                            </div>

                            <div className="grid grid-cols-2 gap-3">
                                <div>
                                <label htmlFor="difficulty" className={labelCls}>Difficulty</label>
                                    <select id="difficulty" {...createForm.register('difficulty')} className={selectCls}>
                                        <option value="EASY">Easy</option>
                                        <option value="MEDIUM">Medium</option>
                                        <option value="HARD">Hard</option>
                                    </select>
                                </div>
                                <div>
                                <label htmlFor="maxPlayers" className={labelCls}>Max Players</label>
                                    <select id="maxPlayers" {...createForm.register('maxPlayers')} className={selectCls}>
                                        <option value={20}>20</option>
                                        <option value={30}>30</option>
                                        <option value={40}>40</option>
                                    </select>
                                </div>
                            </div>

                            <div className="grid grid-cols-2 gap-3">
                                <div>
                                <label htmlFor="questionCount" className={labelCls}>Questions</label>
                                    <select id="questionCount" {...createForm.register('questionCount')} className={selectCls}>
                                        {[10, 15, 20, 25, 30].map((n) => (
                                            <option key={n} value={n}>{n}</option>
                                        ))}
                                    </select>
                                </div>
                                <div>
                                <label htmlFor="timePerQuestion" className={labelCls}>Timer (sec)</label>
                                    <select id="timePerQuestion" {...createForm.register('timePerQuestion')} className={selectCls}>
                                        {[10, 15, 20, 25].map((n) => (
                                            <option key={n} value={n}>{n}s</option>
                                        ))}
                                    </select>
                                </div>
                            </div>

                            <div>
                                <label htmlFor="questionType" className={labelCls}>Question Type</label>
                                <select id="questionType" {...createForm.register('questionType')} className={selectCls}>
                                    <option value="MIXED">Mixed</option>
                                    <option value="SYNONYM">Synonyms Only</option>
                                    <option value="ANTONYM">Antonyms Only</option>
                                </select>
                            </div>

                            <Button type="submit" size="lg" disabled={loading}>
                                {loading ? 'Creating...' : 'Create Room'} <ArrowRight size={18} />
                            </Button>
                        </form>
                    ) : (
                        <form key="join" onSubmit={joinForm.handleSubmit(onJoinRoom)} className="space-y-4">
                            <div>
                                <label htmlFor="roomCode" className={labelCls}>Room Code</label>
                                <div className="relative">
                                    <Hash size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted" />
                                    <input
                                        id="roomCode" {...joinForm.register('roomCode')}
                                        placeholder="AX7K2P" autoComplete="off"
                                        maxLength={6}
                                        className={`${inputCls} pl-9 font-mono tracking-widest uppercase`}
                                        onChange={(e) => joinForm.setValue('roomCode', e.target.value.toUpperCase())}
                                    />
                                </div>
                                {joinForm.formState.errors.roomCode && (
                                    <p role="alert" className="text-red-800 font-mono text-xs mt-1">{joinForm.formState.errors.roomCode.message}</p>
                                )}
                            </div>

                            <div>
                                <label htmlFor="displayName" className={labelCls}>Your Name</label>
                                <input id="displayName" {...joinForm.register('displayName')} placeholder="e.g. Priya" className={inputCls} />
                                {joinForm.formState.errors.displayName && (
                                    <p role="alert" className="text-red-800 font-mono text-xs mt-1">{joinForm.formState.errors.displayName.message}</p>
                                )}
                            </div>

                            <Button type="submit" size="lg" disabled={loading}>
                                {loading ? 'Joining...' : 'Join Room'} <ArrowRight size={18} />
                            </Button>
                        </form>
                    )}
                </div>
            </motion.div>
        </main>
    )
}
