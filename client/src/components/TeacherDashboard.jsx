import { useState } from 'react'
import { useParams } from 'react-router-dom'
import api from '../services/api'
import { nextDifficulty } from '../services/practice'
import Button from './Button'

export default function TeacherDashboard({ results, level, setup }) {
  const { code } = useParams()
  const [report, setReport] = useState(null)
  const [status, setStatus] = useState('idle')
  async function load() {
    setStatus('loading')
    try {
      const {data} = await api.get('/game/' + code + '/insights')
      if (data.sessionId !== results.sessionId) throw Error('Session changed')
      setReport(data)
      setStatus('ready')
    } catch {
      setStatus('error')
    }
  }
  const { learners, rounds } = report ?? {}
  const total = learners * rounds?.length
  const skipped = rounds?.reduce((n, r) => n + r.skipped, 0)
  const correct = rounds?.reduce((n, r) => n + r.correct, 0)
  const suggested = nextDifficulty(level,correct,total)
  const focus = rounds?.filter(r => r.correct < learners).sort((a,b) => a.correct - b.correct).slice(0,3)
  return <section aria-label="Teacher dashboard" className="bg-white rounded-xl border-2 border-ink mt-5 p-4">
    <h2 className="font-bold text-2xl">Teacher dashboard</h2>
    <p className="text-sm my-2">Class results exclude the host and removed players.</p>
    {status === 'error' && <p role="alert">Could not load the report. Try again.</p>}
    {!report && <Button variant="ghost" onClick={load} disabled={status === 'loading'}>
      {status === 'loading' ? 'Loading…' : 'View class results'}
    </Button>}
    {report?.suppressed && <p role="status">At least 3 learners must finish to show a class breakdown.</p>}
    {rounds && <>
      <p role="status" className="font-semibold">{learners} learners · {Math.round(100 * correct / total)}% correct · {skipped} skipped</p>
      <p className="font-bold mt-4">{focus.length ? 'Most missed words' : 'Every learner answered every clue correctly.'}</p>
      <ol className="space-y-2 my-2">
        {focus.map(r => {
          const q = results.questions[r.round-1]
          return <li key={r.round} className="rounded-lg p-3 bg-paper">
            <strong>{q.answer}</strong> · {learners-r.correct} of {learners} missed
            <p>{q.definition}</p><p className="italic">{q.example}</p>
          </li>
        })}
      </ol>
      <details>
        <summary className="min-h-11 py-2 font-bold cursor-pointer">All words</summary>
        <ul className="space-y-3">{rounds.map(r => <li key={r.round}>
          <strong>{results.questions[r.round-1].answer}</strong>
          <div aria-hidden="true" className="h-2 bg-paper rounded-full overflow-hidden my-1">
            <div className="h-full bg-ink-blue" style={{width:(100*r.correct/learners)+'%'}} />
          </div>
          <p className="text-sm">{r.correct} correct · {learners-r.correct-r.skipped} wrong · {r.skipped} skipped</p>
        </li>)}</ul>
      </details>
      <p className="text-sm my-3">For the next class game, try {suggested.toLowerCase()} based on the class accuracy. You can change this before creating the room.</p>
      <Button variant="ghost" className="h-auto min-h-11" onClick={() => setup(suggested)}>Set up next class game</Button>
    </>}
  </section>
}
