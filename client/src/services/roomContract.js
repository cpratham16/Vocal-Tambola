import { z } from 'zod'

const choice = values => z.coerce.number().refine(v => values.includes(v), 'Choose an available option')
const name = z.string().trim().min(2, 'Min 2 chars').max(20, 'Max 20 chars')

export const createSchema = z.object({
  hostDisplayName: name,
  maxPlayers: choice([20, 30, 40]),
  difficulty: z.enum(['EASY', 'MEDIUM', 'HARD']),
  questionCount: choice([10, 15, 20, 25, 30]),
  timePerQuestion: choice([10, 15, 20, 25]),
  questionType: z.enum(['SYNONYM', 'ANTONYM', 'MIXED']),
})

export const joinSchema = z.object({
  roomCode: z.string().trim().toUpperCase().regex(/^[A-HJ-NP-Z2-9]{6}$/, 'Use a 6-character room code'),
  displayName: name,
})
