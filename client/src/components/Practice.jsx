import { useState } from 'react'
import { makePractice, missedWords, chooseWord, nextWord } from '../services/practice'
import Button from './Button'

export default function Practice({ results }) {
  const [quiz, setQuiz] = useState(null)
  const missed = missedWords(results).length
  const [adaptive,setAdaptive] = useState(true)
  const item = quiz?.item
  const picked = quiz?.picked
  function start() {
    setQuiz(makePractice(results,adaptive))
  }
  return <section aria-label="Private practice" className="mt-5 bg-white rounded-xl border-2 border-ink p-4">
    <h2 className="font-bold text-2xl">Private practice</h2>
    <p className="text-sm my-2">Your match score stays the same. Practice ends when you leave or reload.</p>
    {!item && <>
      <label className="flex items-center gap-2 min-h-11">
        <input type="checkbox" checked={adaptive} onChange={e => setAdaptive(e.target.checked)} className="w-5 h-5" />
        Adaptive difficulty
      </label>
      <p className="text-sm mb-3">{adaptive
        ? 'Your match accuracy sets the starting level. Two correct in a row add choices. A miss removes choices.'
        : 'Each question has four choices.'}</p>
    </>}
    {!quiz && missed === 0 && <p className="mb-2 font-bold">Perfect match! Try all the words again.</p>}
    {!quiz && <Button onClick={start} className="h-auto min-h-11">
      {missed ? 'Practice missed words (' + missed + ')' : 'Challenge yourself again'}
    </Button>}
    {quiz && !item && <div>
      <p role="status" className="font-bold my-3">Practice complete · {quiz.score} of {quiz.cards.length} correct</p>
      <Button onClick={start} variant="ghost">Practice again</Button>
    </div>}
    {item && <>
      <p className="font-mono text-sm mt-4">Word {quiz.index + 1} of {quiz.cards.length} · {item.choices.length} choices</p>
      <p className="font-bold text-xl mb-3" aria-live="polite">{item.clueType === 'SYNONYM' ? 'Synonym' : 'Antonym'} of {item.clueWord}</p>
      <div role="group" aria-label="Answer choices" className="grid grid-cols-2 gap-2">
        {item.choices.map(word => <button key={word} disabled={!!picked} onClick={() => setQuiz(current => chooseWord(current,word))}
          className={'min-h-12 p-2 rounded-md border-2 border-ink font-semibold ' +
            (picked && word === item.answer ? 'bg-teal' : word === picked ? 'bg-coral' : 'hover:bg-yellow')}>
          {word}
        </button>)}
      </div>
      <div role="status" className="mt-3">
        {picked && <>
          <p className="font-bold">{picked === item.answer ? 'Correct!' : 'Answer · ' + item.answer}</p>
          <p>{item.definition}</p><p className="italic mb-3">{item.example}</p>
        </>}
      </div>
      <div className="flex flex-wrap gap-2">
        {picked && <Button onClick={() => setQuiz(nextWord(quiz,results.grid))}>
          {quiz.index + 1 === quiz.cards.length ? 'See practice score' : 'Next word'}
        </Button>}
        <Button variant="ghost" onClick={() => setQuiz(null)}>End practice</Button>
      </div>
    </>}
  </section>
}
