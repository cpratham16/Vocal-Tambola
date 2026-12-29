import 'dotenv/config'
import express from 'express'
import Groq from 'groq-sdk'
import { pathToFileURL } from 'node:url'

export const app = express()
app.use(express.json())

const GROQ_API_KEY = process.env.GROQ_API_KEY
const groq = GROQ_API_KEY ? new Groq({ apiKey: GROQ_API_KEY }) : null
const GROQ_MODEL = process.env.GROQ_MODEL || 'llama-3.3-70b-versatile'

const FALLBACK_WORDS = [
    'Jovial', 'Gloomy', 'Brisk', 'Lethargic', 'Ancient', 'Modern', 'Fragile', 'Sturdy',
    'Calm', 'Agitated', 'Brave', 'Timid', 'Scarce', 'Abundant', 'Expand', 'Shrink',
    'Diligent', 'Lazy', 'Candid', 'Deceptive', 'Kindle', 'Extinguish', 'Elevate', 'Lower',
    'Swift', 'Sluggish', 'Vivid', 'Dull', 'Lucid', 'Vague', 'Harmony', 'Conflict',
    'Fierce', 'Gentle', 'Nimble', 'Clumsy', 'Prosper', 'Decline', 'Sincere', 'Insincere',
]

function buildFallbackContent({ question_count, question_types, grid_size }) {
    const safeQuestionCount = Number(question_count) || 10
    const distractorCount = Math.max((Number(grid_size) || safeQuestionCount) - safeQuestionCount, 0)

    const questions = Array.from({ length: safeQuestionCount }, (_, index) => {
        const answer = FALLBACK_WORDS[index % FALLBACK_WORDS.length]
        return {
            round: index + 1,
            clueType: (question_types?.[index % question_types.length] || 'SYNONYM').toUpperCase(),
            clueWord: `Clue ${index + 1}`,
            answer,
            definition: `${answer} is a fallback vocabulary word.`,
            example: `Example sentence using ${answer}.`,
        }
    })

    const usedAnswers = new Set(questions.map((q) => q.answer))
    const distractors = FALLBACK_WORDS.filter((word) => !usedAnswers.has(word)).slice(0, distractorCount)

    return { questions, distractors }
}

const SYSTEM_PROMPT = `You are an English vocabulary expert. 
Generate a word bank for a vocabulary Bingo game.
Always respond with VALID JSON only, no markdown, no explanation.
JSON structure:
{
  "questions": [
    {
      "round": 1,
      "clue_type": "SYNONYM",
      "clue_word": "Happy",
      "answer": "Jovial",
      "definition": "Cheerful and friendly.",
      "example": "She was in a jovial mood at the party."
    }
  ],
  "distractors": ["Sullen", "Morose", "Pensive"]
}
Rules:
- All answers must be different words
- Distractors must not duplicate answers
- Words should be appropriate for the difficulty level
- Easy: common vocab words, Medium: intermediate, Hard: advanced/GRE-level
- Return exactly the number of questions requested
`

app.post('/call', async (req, res) => {
    const { tool } = req.body || {}
    const input = req.body?.input || req.body?.arguments || {}

    if (tool !== 'generate_word_bank') {
        return res.status(400).json({ error: 'Unknown tool: ' + tool })
    }

    const {
        difficulty = 'medium',
        question_count = 10,
        question_types = ['synonym'],
        grid_size = 30,
    } = input
    const safeQuestionTypes = Array.isArray(question_types) && question_types.length
        ? question_types
        : ['synonym']
    const safeQuestionCount = Number(question_count) || 10
    const safeGridSize = Number(grid_size) || 30

    const userPrompt = `Generate a vocabulary Bingo word bank with these parameters:
- Difficulty: ${difficulty}
- Number of questions: ${safeQuestionCount}
- Question types: ${safeQuestionTypes.join(' and ')}
- Grid size (total words needed): ${safeGridSize}
- Distractors needed: ${safeGridSize - safeQuestionCount} (fill remaining grid cells with plausible but incorrect words)

Generate exactly ${safeQuestionCount} questions and exactly ${safeGridSize - safeQuestionCount} distractors.
`

    try {
        if (!groq) {
            return res.json({ content: buildFallbackContent({ question_count, question_types, grid_size }) })
        }

        const completion = await groq.chat.completions.create({
            model: GROQ_MODEL,
            messages: [
                { role: 'system', content: SYSTEM_PROMPT },
                { role: 'user', content: userPrompt },
            ],
            temperature: 0.7,
            max_tokens: 4096,
        })

        const text = completion.choices[0].message.content.trim()

        // Parse JSON from response
        let json
        try {
            // Strip markdown code blocks if present
            const cleaned = text.replace(/```json?\n?/g, '').replace(/```\n?/g, '').trim()
            json = JSON.parse(cleaned)
        } catch (parseErr) {
            console.error('[MCP] JSON parse error:', parseErr.message)
            console.error('[MCP] Raw response:', text)
            return res.status(500).json({ error: 'Invalid JSON from LLM', raw: text })
        }

        // Normalize keys (clue_type → clueType etc)
        const normalized = {
            questions: json.questions.map((q, i) => ({
                round: q.round || i + 1,
                clueType: (q.clue_type || q.clueType || 'SYNONYM').toUpperCase(),
                clueWord: q.clue_word || q.clueWord || '',
                answer: q.answer || '',
                definition: q.definition || '',
                example: q.example || '',
            })),
            distractors: json.distractors || [],
        }

        res.json({ content: normalized })
    } catch (err) {
        console.error('[MCP] Groq API error:', err.message)
        res.json({ content: buildFallbackContent({ question_count: safeQuestionCount, question_types: safeQuestionTypes, grid_size: safeGridSize }) })
    }
})

app.get('/health', (req, res) => res.json({ status: 'ok', model: groq ? GROQ_MODEL : 'fallback' }))

const PORT = process.env.PORT || 3001
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    app.listen(PORT, '127.0.0.1', () => console.log(`Word bank listening on port ${PORT}`))
}
