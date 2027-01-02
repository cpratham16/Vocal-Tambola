import { useNavigate } from 'react-router-dom'
import { useGameStore } from '../store/useGameStore'
import { useAuthStore } from '../store/useAuthStore'
import { nextDifficulty } from '../services/practice'
import { usePronunciation } from '../components/Speech'
import Practice from '../components/Practice'
import TeacherDashboard from '../components/TeacherDashboard'
import { useRoomStore } from '../store/useRoomStore'
import Button from '../components/Button'

export default function ResultsPage() {
  const pronounce = usePronunciation()
  const navigate = useNavigate()
  const isHost = useRoomStore(s => s.isHost)
  const level = useRoomStore(s => s.config.difficulty)
  const results = useGameStore(s => s.results)
  const { playerId, clearAuth } = useAuthStore()
  if (!results) return <p role="status">Retrieving results…</p>
  const { scores, attempts, grid, questions } = results
  function setup(suggested) {
    clearAuth()
    navigate('/',{replace:true,state:{suggested}})
  }
  const personal = nextDifficulty(level,attempts.filter(a => a.correct).length,questions.length)
  const history = new Map(attempts.map(a => [a.round, a]))
  return <main className="max-w-2xl mx-auto px-4 py-8">
    <h1 className="text-4xl font-extrabold mb-6">Results</h1>
    <ol aria-label="Scoreboard" className="rounded-xl border-3 border-ink bg-white overflow-hidden">
      {scores.map(s => <li key={s.playerId} className={`flex items-center gap-3 p-3 border-b border-rule ${s.rank === 1 ? 'bg-yellow' : ''}`}>
        <b>#{s.rank}</b>
        <div className="flex-1 min-w-0 break-words">
          <strong>{s.displayName}{s.playerId === playerId && ' (you)'}</strong>
          <p className="text-sm">{s.correctCount} correct · Best streak {s.maxStreak}{s.bingoAchieved && ' · Bingo +200'}</p>
        </div>
        <strong className="font-mono">{s.totalScore} pts</strong>
      </li>)}
    </ol>
    {isHost && <TeacherDashboard results={results} level={level} setup={setup} />}
    <Practice key={results.sessionId} results={results} />
    <h2 className="font-bold text-2xl mt-6 mb-3">Your board</h2>
    <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Your word board">
      <div className="grid gap-1" style={{ gridTemplateColumns: `repeat(${grid[0].length}, minmax(80px, 1fr))` }}>
        {grid.flat().map((word, index) => {
          const question = questions.find(q => q.answer === word)
          const picked = attempts.filter(a => a.cellIndex === index)
          const correct = picked.some(a => a.correct)
          const wrong = picked.some(a => !a.correct)
          return <div key={word} className={`min-h-12 p-1 border-2 rounded-md text-xs break-words ${correct ? 'bg-teal' : wrong ? 'bg-coral' : question ? 'bg-yellow' : 'bg-white'}`}>
            <strong>{word}</strong>
            <p>{correct ? 'Correct' : question ? 'Missed' : !wrong ? 'Extra' : ''}{wrong && ' · Wrong pick'}</p>
          </div>
        })}
      </div>
    </div>
    <h2 className="font-bold text-2xl mt-6">Vocabulary review</h2>
    <ol className="my-4 space-y-3">
      {questions.map(q => {
        const a = history.get(q.round)
        return <li key={q.round} className="bg-white border-2 border-ink rounded-lg p-4">
          <p className="font-mono text-sm">{q.round}. {q.clueType.toLowerCase()} of {q.clueWord}</p>
          <h3 className="text-xl font-bold">{q.answer}</h3>
          {pronounce && <button className="min-h-11 text-sm underline font-bold" onClick={() => pronounce(q.answer)}>
            Pronounce {q.answer}
          </button>}
          <p>{q.definition}</p><p className="italic my-2">{q.example}</p>
          <p className="font-bold">{a?.correct ? 'Correct' : a?.selectedWord ? 'You chose ' + a.selectedWord : 'Skipped'} · {a?.points || 0} pts</p>
        </li>
      })}
    </ol>
    <div className="space-y-3">
      <p className="text-sm">Based on your answers, try a new game on {personal.toLowerCase()}.</p>
      <Button size="lg" variant="ghost" onClick={() => setup(personal)}>Set up my next game</Button>
      <Button size="lg" onClick={() => setup()}>Play Again</Button>
    </div>
  </main>
}
