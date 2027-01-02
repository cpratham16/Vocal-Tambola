import {it, expect} from 'vitest'
import {makePractice, missedWords} from './practice'

const results = {
  grid:[['kind','rich','dark'],['new','rare','blue']],
  questions:['kind','rich','dark'].map((answer,i) => ({answer,round:i+1})),
  attempts:[{round:1,correct:true},{round:2,correct:false,cellIndex:3},{round:3,cellIndex:null}],
}

it('offers missed and skipped clues and leaves match results unchanged', () => {
  const original = structuredClone(results)
  const cards = makePractice(results, () => 0.25)
  expect(cards.map(c => c.round).sort()).toEqual([2,3])
  for (const c of cards) {
    expect(new Set(c.choices).size).toBe(4)
    expect(c.choices).toContain(c.answer)
  }
  expect(results).toEqual(original)
})

it('handles a perfect score', () => {
  expect(missedWords({...results,attempts:results.attempts.map(a => ({...a,correct:true}))})).toEqual([])
})
