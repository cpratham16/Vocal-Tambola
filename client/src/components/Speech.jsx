import { useEffect, useState } from 'react'
import { Volume2 } from 'lucide-react'
import { toast } from 'sonner'

function voice() {
  if (!window.SpeechSynthesisUtterance) return
  return window.speechSynthesis?.getVoices().find(v => v.localService && /^en(-|$)/i.test(v.lang))
}

function useVoice() {
  const [available, setAvailable] = useState(() => Boolean(voice()))
  useEffect(() => {
    const synth = window.speechSynthesis
    const update = () => setAvailable(Boolean(voice()))
    synth?.addEventListener('voiceschanged', update)
    update()
    return () => {
      synth?.removeEventListener('voiceschanged', update)
      synth?.cancel()
    }
  }, [])
  return available
}

function speak(text) {
  const selected = voice()
  if (!selected || !text) return
  const phrase = new SpeechSynthesisUtterance(text)
  phrase.voice = selected
  phrase.lang = selected.lang
  phrase.rate = 0.9
  phrase.onerror = event => {
    if (!['canceled','interrupted'].includes(event.error)) toast.error('Could not play audio. Check your device voice settings.')
  }
  window.speechSynthesis.cancel()
  window.speechSynthesis.speak(phrase)
}

export function ClueSpeech({ question, active, round }) {
  const available = useVoice()
  const [enabled, setEnabled] = useState(false)
  const prompt = active && question ? 'Find the ' + question.clueType.toLowerCase() + ' of ' + question.clueWord : ''
  useEffect(() => {
    if (!available) return
    if (enabled && prompt) speak(prompt)
    return () => window.speechSynthesis.cancel()
  }, [available, enabled, prompt, round])
  if (!available) return <p className="text-sm mt-3">Read-aloud needs an English voice installed on this device.</p>
  return <div className="flex flex-wrap justify-between items-center mt-2 text-sm">
    <label className="flex gap-2 items-center min-h-11">
      <input type="checkbox" className="w-5 h-5" checked={enabled} onChange={e => setEnabled(e.target.checked)} />
      Read clues aloud
    </label>
    <button className="flex items-center min-h-11 gap-2 font-bold disabled:text-ink-muted"
      disabled={!prompt} onClick={() => speak(prompt)}>
      <Volume2 aria-hidden="true" size={18} /> Replay clue
    </button>
  </div>
}

export function usePronunciation() {
  const available = useVoice()
  return available ? speak : null
}
