import { useState } from 'react'
import { levels } from '../services/practice'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { useForm, useWatch } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { createSchema, joinSchema } from '../services/roomContract'
import { ArrowRight, Hash } from 'lucide-react'
import { roomError } from '../services/roomErrors'
import { checkVocabulary } from '../services/vocabulary'
import VocabularyEditor from '../components/VocabularyEditor'
import Button from '../components/Button'
import { roomService } from '../services/roomService'
import { useAuthStore } from '../store/useAuthStore'

const inputCls = 'bg-white border-2 border-rule focus:border-ink h-12 px-2 sm:px-4 rounded-md font-body text-base placeholder:text-ink-muted outline-none transition-colors w-full'
const labelCls = 'font-mono text-xs font-medium tracking-wide text-ink-muted uppercase mb-1 block'
const selectCls = `${inputCls} cursor-pointer`

export default function HomePage() {
    const navigate = useNavigate()
    const suggested = useLocation().state?.suggested
    const setAuth = useAuthStore((s) => s.setAuth)
    const [params] = useSearchParams()
    const invite = params.get('join')?.toUpperCase()
    const [activeTab, setActiveTab] = useState(invite ? 'join' : 'create')
    const [loading, setLoading] = useState(false)

    const createForm = useForm({
        resolver: zodResolver(createSchema),
        defaultValues: {
            hostDisplayName: '',
            maxPlayers: 30,
            difficulty: levels.includes(suggested) ? suggested : 'MEDIUM',
            questionCount: 20,
            timePerQuestion: 20,
            questionType: 'MIXED',
        },
    })

    const [custom, setCustom] = useState(false)
    const [vocabulary, setVocabulary] = useState('')
    const [count, type] = useWatch({control:createForm.control, name:['questionCount','questionType']})

    const joinForm = useForm({
        resolver: zodResolver(joinSchema),
        defaultValues: { roomCode: /^[A-HJ-NP-Z2-9]{6}$/.test(invite) ? invite : '', displayName: '' },
    })

    async function onCreateRoom(data) {
        try {
            setLoading(true)
            if (custom && checkVocabulary(vocabulary, data.questionCount)) {
                document.getElementById('vocabulary')?.focus()
                return
            }
            const res = await roomService.createRoom(custom ? {...data, vocabulary} : data)
            setAuth({ roomCode: res.roomCode, token: res.token, playerId: res.playerId, displayName: data.hostDisplayName, isHost: true })
            navigate(`/room/${res.roomCode}/lobby`)
        } catch (err) {
            createForm.setError('root.server', { message: roomError(err, 'Could not create a room. Check your connection and try again.') })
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
            navigate(`/room/${code}/lobby`)
        } catch (err) {
            joinForm.setError('root.server', { message: roomError(err, 'Could not join this room. Check your connection and try again.') })
        } finally {
            setLoading(false)
        }
    }

    return (
        <main className="min-h-screen bg-paper flex flex-col items-center justify-center px-4 py-12">
            {/* Header */}
            <div className="enter-title text-center mb-10">
                <h1 className="font-display font-extrabold text-4xl sm:text-5xl tracking-tight text-ink">
                    WordBingo
                </h1>
                <p className="font-body text-ink-muted mt-2 text-base">
                    Real-time vocabulary game · Synonyms & Antonyms
                </p>
                <p className="font-mono text-xs tracking-widest text-ink-muted mt-2 uppercase">
                    Easy · Medium · Hard
                </p>
            </div>

            {/* Card */}
            <div className="enter-card bg-white border-3 border-ink rounded-xl w-full max-w-md shadow-none">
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

                <div className="p-4 sm:p-6">
                    {activeTab === 'create' ? (
                        <form key="create" onSubmit={createForm.handleSubmit(onCreateRoom)} className="space-y-4">
                            <div>
                                <label htmlFor="hostDisplayName" className={labelCls}>Your Name</label>
                                <input id="hostDisplayName" aria-invalid={!!createForm.formState.errors.hostDisplayName} aria-describedby={createForm.formState.errors.hostDisplayName ? 'hostDisplayName-error' : undefined} {...createForm.register('hostDisplayName')} placeholder="e.g. Rohan" className={inputCls} />
                                {createForm.formState.errors.hostDisplayName && (
                                    <p role="alert" id="hostDisplayName-error" className="text-red-800 font-mono text-xs mt-1">{createForm.formState.errors.hostDisplayName.message}</p>
                                )}
                            </div>

                            {levels.includes(suggested) && <p className="text-sm">We selected {suggested.toLowerCase()} based on the last game. You can change it below.</p>}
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

                            <div className="rounded-lg border-2 border-rule p-3">
                                <label className="flex items-center gap-2 font-semibold min-h-9">
                                    <input className="h-5 w-5" type="checkbox" checked={custom}
                                        onChange={e => setCustom(e.target.checked)} />
                                    Use custom vocabulary
                                </label>
                                {custom && <VocabularyEditor text={vocabulary} onChange={setVocabulary} count={count} type={type} />}
                            </div>
                            {createForm.formState.errors.root?.server && (
                                <p role="alert" className="text-red-800 text-sm">{createForm.formState.errors.root.server.message}</p>
                            )}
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
                                        id="roomCode" aria-invalid={!!joinForm.formState.errors.roomCode} aria-describedby={joinForm.formState.errors.roomCode ? 'roomCode-error' : undefined} {...joinForm.register('roomCode')}
                                        placeholder="AX7K2P" autoComplete="off"
                                        maxLength={6}
                                        className={`${inputCls} pl-9 font-mono tracking-widest uppercase`}
                                        onChange={(e) => joinForm.setValue('roomCode', e.target.value.toUpperCase())}
                                    />
                                </div>
                                {joinForm.formState.errors.roomCode && (
                                    <p role="alert" id="roomCode-error" className="text-red-800 font-mono text-xs mt-1">{joinForm.formState.errors.roomCode.message}</p>
                                )}
                            </div>

                            <div>
                                <label htmlFor="displayName" className={labelCls}>Your Name</label>
                                <input id="displayName" aria-invalid={!!joinForm.formState.errors.displayName} aria-describedby={joinForm.formState.errors.displayName ? 'displayName-error' : undefined} {...joinForm.register('displayName')} placeholder="e.g. Priya" className={inputCls} />
                                {joinForm.formState.errors.displayName && (
                                    <p role="alert" id="displayName-error" className="text-red-800 font-mono text-xs mt-1">{joinForm.formState.errors.displayName.message}</p>
                                )}
                            </div>

                            {joinForm.formState.errors.root?.server && (
                                <p role="alert" className="text-red-800 text-sm">{joinForm.formState.errors.root.server.message}</p>
                            )}
                            <Button type="submit" size="lg" disabled={loading}>
                                {loading ? 'Joining...' : 'Join Room'} <ArrowRight size={18} />
                            </Button>
                        </form>
                    )}
                </div>
            </div>
        </main>
    )
}
