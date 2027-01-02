function shuffle(values, random) {
  const copy = [...values]
  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1))
    const temp = copy[i]
    copy[i] = copy[j]
    copy[j] = temp
  }
  return copy
}

export function missedWords({questions, attempts}) {
  const correct = new Set(attempts.filter(a => a.correct).map(a => a.round))
  return questions.filter(q => !correct.has(q.round))
}

export const levels = ['EASY','MEDIUM','HARD']
const counts = [2,4,6]

function band(accuracy) {
  return accuracy < 0.5 ? 0 : accuracy >= 0.8 ? 2 : 1
}

export function nextDifficulty(level, correct, total) {
  const current = levels.indexOf(level)
  if (!total || current < 0) return level
  return levels[Math.max(0,Math.min(2,current + band(correct / total) - 1))]
}

function draw(cards, index, grid, level, random) {
  const question = cards[index]
  if (!question) return null
  const pool = grid.flat().filter(w => w !== question.answer)
  const others = shuffle(pool,random).slice(0,counts[level]-1)
  return {...question,choices:shuffle([...others,question.answer],random)}
}

export function makePractice(results, adaptive = true, random = Math.random) {
  const missed = missedWords(results)
  const cards = shuffle(missed.length ? missed : results.questions,random)
  const level = adaptive ? band((results.questions.length-missed.length)/results.questions.length) : 1
  return {cards, adaptive, level, index:0, streak:0, score:0, picked:null,
    item:draw(cards,0,results.grid,level,random)}
}

export function chooseWord(quiz, word) {
  if (!quiz.item || quiz.picked || !quiz.item.choices.includes(word)) return quiz
  const right = word === quiz.item.answer
  return {...quiz,picked:word, score:quiz.score + Number(right), streak:right ? quiz.streak+1 : 0}
}

export function nextWord(quiz, grid, random = Math.random) {
  if (!quiz.picked || !quiz.item) return quiz
  let {level, streak} = quiz
  if (quiz.adaptive && streak === 0) level = Math.max(0,level-1)
  if (quiz.adaptive && streak === 2) {
    level = Math.min(2,level+1)
    streak = 0
  }
  const index = quiz.index + 1
  return {...quiz, index, level, streak, picked:null, item:draw(quiz.cards,index,grid,level,random)}
}
