import { useState } from 'react'
import { checkVocabulary } from '../services/vocabulary'

export default function VocabularyEditor({text, onChange, count, type}) {
  const [fileError, setFileError] = useState('')
  const issue = checkVocabulary(text, count)
  async function importFile(event) {
    const file = event.target.files?.[0]
    if (!file) return
    event.target.value = ''
    try {
      if (file.size > 31000) throw Error()
      const data = await file.text()
      if (data.includes('\u0000')) throw Error()
      setFileError('')
      onChange(data)
    } catch {
      setFileError('Use a UTF-8 text file up to 31 KB. The editor still contains your previous list.')
    }
  }
  return <div className="space-y-2 text-sm">
    <p id="vocabulary-help">Enter {count} rows in lesson order. Separate fields with a pipe or tab.
      {' '}{type === 'MIXED' ? 'Use synonyms on odd rows and antonyms on even rows.' :
        type === 'SYNONYM' ? 'Use a synonym for each clue.' : 'Use an antonym for each clue.'}
      {' '}Difficulty sets the extra board words.</p>
    <a className="block underline font-semibold py-2" href="/synonyms.tsv" download>Download a 10-word synonym example</a>
    <label htmlFor="vocabulary" className="font-bold block">Word | Clue | Definition | Example</label>
    <textarea id="vocabulary" value={text} onChange={e => { setFileError(''); onChange(e.target.value) }}
      aria-describedby="vocabulary-help vocabulary-check" aria-invalid={Boolean(issue)}
      placeholder={'swift | ' + (type === 'ANTONYM' ? 'slow' : 'quick') + ' | Moving fast. | The fox was swift.'}
      rows={6} className="w-full min-w-0 px-2 py-2 font-mono text-sm border-2 border-ink rounded-md" />
    <p id="vocabulary-check" role="status" className={issue ? 'text-red-800' : 'font-bold'}>
      {issue || count + ' rows ready. Check the meanings before starting.'}
    </p>
    <label className="block">Import .txt or .tsv to replace this list
      <input type="file" accept=".txt,.tsv,text/plain,text/tab-separated-values" onChange={importFile}
        className="block w-full mt-1" />
    </label>
    {fileError && <p role="alert">{fileError}</p>}
    <p>Use lesson content only. Players see definitions and examples in their reviews.</p>
  </div>
}
