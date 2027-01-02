export function checkVocabulary(text, count) {
  const rows = text.split(/\r?\n/).map(line => line.trim()).filter(Boolean)
  const words = new Set()
  const clues = new Set()
  if (rows.length !== Number(count)) return 'Add exactly ' + count + ' rows. You have ' + rows.length + '.'
  if (text.length > 24000 || new TextEncoder().encode(JSON.stringify(text)).length > 31000)
    return 'Shorten your list to fit the upload limit.'
  for (const [i,row] of rows.entries()) {
    const label = 'Row ' + (i + 1) + ' — '
    const fields = row.split(/[|\t]/).map(value => value.trim())
    if (fields.length !== 4 || fields.some(value => !value))
      return label + 'Enter a word, clue, definition and example.'
    const [word,clue,definition,example] = fields
    if (!/^[A-Za-z][A-Za-z'-]{0,29}$/.test(word)) return label + 'Use one English word of up to 30 letters.'
    if (!/^[A-Za-z][A-Za-z '-]{0,49}$/.test(clue)) return label + 'Use an English clue of up to 50 characters.'
    if (definition.length > 300 || example.length > 300) return label + 'Use at most 300 characters per definition and example.'
    const a = word.toLowerCase(), b = clue.toLowerCase()
    if (words.has(a) || clues.has(b)) return label + 'Each word and each clue must be unique.'
    if (a === b || clues.has(a) || words.has(b)) return label + 'A clue cannot also be a board word.'
    words.add(a)
    clues.add(b)
  }
  return ''
}
