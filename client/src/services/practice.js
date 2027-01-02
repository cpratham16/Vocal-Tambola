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

export function makePractice(results, random = Math.random) {
  const words = results.grid.flat()
  return shuffle(missedWords(results), random).map(q => {
    const others = shuffle(words.filter(w => w !== q.answer), random).slice(0, 3)
    return { ...q, choices: shuffle([...others, q.answer], random) }
  })
}
