import {it, expect} from 'vitest'
import {makePractice, missedWords, chooseWord, nextWord, nextDifficulty} from './practice'

const results = {
  grid:[['kind','rich','dark'],['new','rare','blue']],
  questions:['kind','rich','dark','new','rare','blue'].map((answer,i) => ({answer,round:i+1})),
  attempts:[{round:1,correct:true},{round:2,correct:false,cellIndex:3},{round:3,cellIndex:null}],
}

it('offers missed and skipped clues and leaves match results unchanged', () => {
  const original = structuredClone(results)
  const quiz = makePractice(results,false,() => 0.25)
  expect(quiz.cards.map(c => c.round).sort()).toEqual([2,3,4,5,6])
  expect(new Set(quiz.item.choices).size).toBe(4)
  expect(quiz.item.choices).toContain(quiz.item.answer)
  expect(results).toEqual(original)
})

it('offers a challenge with every word after a perfect score', () => {
  const perfect = {...results,attempts:results.questions.map(a => ({...a,correct:true}))}
  expect(missedWords(perfect)).toEqual([])
  const quiz = makePractice(perfect)
  expect(quiz.cards).toHaveLength(6)
  expect(quiz.item.choices).toHaveLength(6)
})

it('adapts after pairs of correct answers and steps down after misses', () => {
  let quiz = makePractice({...results,attempts:[]})
  for (const size of [2,2,4,4,6,4]) {
    expect(new Set(quiz.item.choices).size).toBe(size)
    expect(quiz.item.choices).toContain(quiz.item.answer)
    expect(nextWord(quiz,results.grid)).toBe(quiz)
    expect(chooseWord(quiz,'foreign')).toBe(quiz)
    const pick = size === 6 ? quiz.item.choices.find(w => w !== quiz.item.answer) : quiz.item.answer
    const answered = chooseWord(quiz,pick)
    expect(chooseWord(answered,pick)).toBe(answered)
    quiz = nextWord(answered,results.grid)
  }
  expect(quiz.item).toBeNull()
  expect(quiz.score).toBe(5)
})

it('keeps fixed mode at four choices', () => {
  let quiz = makePractice(results,false)
  while (quiz.item) {
    expect(quiz.item.choices).toHaveLength(4)
    quiz = nextWord(chooseWord(quiz,quiz.item.answer),results.grid)
  }
})

it('moves one level at most using raw accuracy including skips', () => {
  expect(nextDifficulty('MEDIUM',4,10)).toBe('EASY')
  expect(nextDifficulty('MEDIUM',5,10)).toBe('MEDIUM')
  expect(nextDifficulty('MEDIUM',7,10)).toBe('MEDIUM')
  expect(nextDifficulty('MEDIUM',8,10)).toBe('HARD')
  expect(nextDifficulty('EASY',0,10)).toBe('EASY')
  expect(nextDifficulty('HARD',0,10)).toBe('MEDIUM')
  expect(nextDifficulty('HARD',10,10)).toBe('HARD')
  expect(nextDifficulty('MEDIUM',0,0)).toBe('MEDIUM')
})
