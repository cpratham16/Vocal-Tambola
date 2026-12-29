import 'dotenv/config'
import express from 'express'
import Groq from 'groq-sdk'
import { z } from 'zod'
import { pathToFileURL } from 'node:url'

const inputSchema = z.object({
    difficulty: z.enum(['EASY', 'MEDIUM', 'HARD']),
    question_count: z.union([10,15,20,25,30].map(n => z.literal(n))),
    question_types: z.array(z.enum(['SYNONYM', 'ANTONYM'])).min(1).max(2),
    grid_size: z.number().int().min(20).max(36),
}).strict().refine(i => i.grid_size > i.question_count)
const text = z.string().trim().min(1).max(300)
const outputSchema = z.object({
    questions: z.array(z.object({
        round: z.number().int().positive(), clueType: z.enum(['SYNONYM', 'ANTONYM']),
        clueWord: text.max(50), answer: text.max(30), definition: text, example: text,
    })).max(30),
    distractors: z.array(text.max(30)).max(26),
})

export function createApp({ token, provider, model }) {
    const app = express()
    app.use(express.json({ limit: '8kb' }))
    app.get('/health', (_, res) => res.json({ configured: Boolean(token && provider) }))
    app.post('/call', async (req, res) => {
        if (!token || !provider) return res.sendStatus(503)
        if (req.get('authorization') !== `Bearer ${token}`) return res.sendStatus(401)
        const parsed = inputSchema.safeParse(req.body?.input)
        if (!parsed.success || req.body?.tool !== 'generate_word_bank') return res.sendStatus(400)
        const input = parsed.data
        try {
            const result = await provider.chat.completions.create({
                model, max_tokens: 4096, temperature: 0.6,
                messages: [
                    { role: 'system', content: 'Return JSON only with questions (round numbered from 1, clueType, clueWord, answer, definition, example) and distractors (strings). Use English. Use the requested uppercase clue types. Every answer must be a unique single word. No repeated clues or cells. Do not use clues as cells. Exactly one suitable cell per clue. Include a natural example for each answer.' },
                    { role: 'user', content: JSON.stringify({ ...input, distractor_count: input.grid_size - input.question_count }) },
                ],
            })
            const content = outputSchema.parse(JSON.parse(result.choices[0].message.content))
            if (content.questions.length !== input.question_count ||
                content.distractors.length + content.questions.length !== input.grid_size) return res.sendStatus(502)
            return res.json({ content })
        } catch {
            return res.sendStatus(502)
        }
    })
    return app
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    const provider = process.env.GROQ_API_KEY
        ? new Groq({ apiKey: process.env.GROQ_API_KEY, maxRetries: 0, timeout: 10000 }) : null
    const app = createApp({ provider, token: process.env.BANK_TOKEN, model: process.env.GROQ_MODEL || 'llama-3.3-70b-versatile' })
    app.listen(process.env.PORT || 3001, process.env.BANK_HOST || '127.0.0.1')
}
