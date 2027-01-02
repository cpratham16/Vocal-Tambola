import { expect, it } from 'vitest'
import { checkVocabulary } from './vocabulary'

const words = 'kind|gentle|Friendly.|Be kind.\nrich|wealthy|Having money.|He is rich.'

it('accepts pasted and imported vocabulary with Windows line endings', () => {
  expect(checkVocabulary(words,2)).toBe('')
  expect(checkVocabulary(words.replaceAll('|','\t').replace('\n','\r\n'), '2')).toBe('')
})
it('rejects invalid sizes, duplicate words and ambiguous clues', () => {
  expect(checkVocabulary(words,10)).toMatch(/exactly 10/)
  expect(checkVocabulary(words.replace('rich','KIND'),2)).toMatch(/unique/)
  expect(checkVocabulary(words.replace('gentle','Rich'),2)).toMatch(/board word/)
  expect(checkVocabulary(words.replace('wealthy','gentle'),2)).toMatch(/unique/)
  expect(checkVocabulary(words.replace('wealthy',''),2)).toMatch(/Row 2/)
  expect(checkVocabulary(words.replace('Friendly.', 'a'.repeat(301)),2)).toMatch(/300/)
})
