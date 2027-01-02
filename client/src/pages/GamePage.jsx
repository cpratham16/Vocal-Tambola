import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { ClueSpeech } from '../components/Speech'
import GridCell from '../components/GridCell'
import CountdownTimer from '../components/CountdownTimer'
import QuestionBanner from '../components/QuestionBanner'
import { useGameStore } from '../store/useGameStore'
import { useRoomStore } from '../store/useRoomStore'
import { useAuthStore } from '../store/useAuthStore'
import { submit } from '../services/wsService'
import { roomService } from '../services/roomService'
import { toast } from 'sonner'

export default function GamePage() {
  const { code } = useParams()
  const { state, pending, connected, syncError } = useGameStore()
  const { isHost, players } = useRoomStore()
  const { playerId } = useAuthStore()
  const deadline = state?.localDeadline
  const [remaining, setRemaining] = useState(0)
  useEffect(() => {
    if (!deadline) return
    let timer
    function tick() {
      const ms = deadline - Date.now()
      const seconds = Math.max(0, Math.ceil(ms / 1000))
      setRemaining(seconds)
      // Render at the next visible second change, recalculating after background throttling.
      if (seconds) timer = setTimeout(tick, ms - (seconds - 1) * 1000 + 1)
    }
    tick()
    return () => clearTimeout(timer)
  }, [deadline])
  if (!state) return <p role="status">Restoring match…</p>
  const { grid, phase, currentRound, totalRounds, currentQuestion, sessionId, myCell } = state
  const active = phase === 'ROUND_ACTIVE'
  const disabled = !active || !connected || syncError || !remaining || myCell != null || !!pending
  function choose(cellIndex) {
    if (disabled || useGameStore.getState().pending || Date.now() >= state.localDeadline) return
    submit(code, { sessionId, round: currentRound, cellIndex, commandId: crypto.randomUUID() })
  }
  return <main className="min-h-screen max-w-2xl mx-auto p-4">
    <h1 className="font-mono text-sm mb-3">Room {code} · Round {currentRound} of {totalRounds}</h1>
    <div aria-live="polite">
      {currentQuestion && <QuestionBanner {...currentQuestion} round={currentRound} total={totalRounds} />}
      {phase === 'COUNTDOWN' && <h2 className="text-3xl font-bold">Get ready</h2>}
    </div>
    {active ? <CountdownTimer remaining={remaining} total={state.totalSec} /> :
      <p className="mt-4 font-mono">{phase === 'COUNTDOWN' ? 'Starting' : 'Next round'} in {remaining}s</p>}
    <ClueSpeech active={active && connected && !syncError && remaining > 0} question={currentQuestion} round={currentRound} />
    <p role="status" className="py-3 text-sm font-semibold">
      {!connected || syncError ? 'Answers paused while reconnecting.' : myCell != null ? 'Answer saved' : pending ? 'Saving your answer…' :
        active && remaining ? 'Choose one word. Your first selection is final.' : 'Wait for the next clue.'}
    </p>
    <span className="sr-only" role="status">{active && remaining === 5 ? 'Five seconds remaining' : ''}</span>
    <div className="overflow-x-auto pb-2" tabIndex={0} aria-label="Word board" role="region">
      <div className="grid gap-1.5" style={{ gridTemplateColumns: `repeat(${grid[0].length}, minmax(54px, 1fr))` }}>
        {grid.flat().map((word, index) => <GridCell key={word} word={word}
          state={index === (myCell ?? pending?.cellIndex) ? 'selected' : 'idle'}
          disabled={disabled} onSelect={() => choose(index)} />)}
      </div>
    </div>
    {isHost && <details className="mt-4">
      <summary className="min-h-12 py-3">Manage players</summary>
      {players.filter(p => p.playerId !== playerId).map(p =>
        <button key={p.playerId} className="min-h-12 px-3 border-2 border-ink" onClick={() =>
          roomService.kickPlayer(code, p.playerId).catch(() => toast.error('Could not remove player'))}>
          Remove {p.displayName}
        </button>)}
    </details>}
  </main>
}
