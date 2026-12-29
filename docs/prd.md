# Product Requirements Document (PRD)

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.
## WordBingo — Multiplayer English Vocabulary Game

**Version:** 1.0  
**Last Updated:** 2026-03-18  
**Status:** Draft  

---

## 1. Executive Summary

WordBingo is a real-time, multiplayer vocabulary-learning game built on a Tambola/Bingo mechanics. Players join a shared room, receive an identical word grid, and mark answers to synonym/antonym clues as they appear on screen. Scores are revealed at the end with word definitions and examples — reinforcing English vocabulary in an engaging group format.

---

## 2. Problem Statement

Vocabulary learning in group settings is passive and often unengaging. Existing tools (flashcards, quizzes) are single-player and lack the social tension and fun of a live game. WordBingo solves this by turning vocabulary practice into a live competitive event that teachers, friends, or teams can play together.

---

## 3. Goals and Success Metrics

| Goal | Metric | Target |
|---|---|---|
| Engagement | Avg session completion rate | ≥ 80% |
| Learning | % of answers correct per session | Improve ≥ 10% after 3 sessions |
| Retention | Users returning within 7 days | ≥ 40% |
| Scale | Max concurrent rooms | 500+ |
| Latency | Question broadcast delay | < 200ms |

---

## 4. Stakeholders

| Role | Responsibility |
|---|---|
| Host / Party Leader | Creates room, configures settings, manages players |
| Player | Joins room, marks grid, views score at end |


---

## 5. User Personas

### Persona 1 — Rohan (Teacher)
- Creates a room for 30 students
- Sets difficulty to Medium, timer to 20 sec, 20 questions
- Wants the game to reinforce today's vocabulary lesson

### Persona 2 — Priya (Student / Player)
- Joins via a room code shared in class
- Wants to win, motivated by the scoreboard
- Learns word meanings through the post-game reveal

### Persona 3 — Arjun (Friend Group Host)
- Creates a casual room for 10 friends
- Picks Hard difficulty, 25 questions, 10-second timer
- Wants competitive fun with instant results

---

## 6. Features and Requirements

### 6.1 Room Management

| ID | Feature | Priority |
|---|---|---|
| RM-01 | Host can create a room and receive a 6-character alphanumeric code | P0 |
| RM-02 | Players join via room code — no account required (display name only) | P0 |
| RM-03 | Host can set max players: 20, 30, or 40 (hard cap 40) | P0 |
| RM-04 | Host can kick / remove any player before or during the game | P0 |
| RM-05 | Host can close the lobby and start the game | P0 |
| RM-06 | Room auto-expires after 2 hours of inactivity | P1 |


> **Max player recommendation:** 40 players. 50 causes WebSocket fan-out overhead and makes the scoreboard unreadable. 40 balances classroom size and server load.

### 6.2 Game Configuration (Host Only)

| ID | Setting | Options | Default |
|---|---|---|---|
| GC-01 | Difficulty | Easy / Medium / Hard | Medium |
| GC-02 | Number of questions | 10 / 15 / 20 / 25 / 30 | 20 |
| GC-03 | Time per question | 10 / 15 / 20 / 25 seconds | 20 sec |
| GC-04 | Question type | Synonym only / Antonym only / Mixed | Mixed |

### 6.3 Grid Mechanics

| ID | Feature | Priority |
|---|---|---|
| GM-01 | Grid is generated before the game starts and sent to all players simultaneously | P0 |
| GM-02 | Grid is identical for every player in the room | P0 |
| GM-03 | Grid contains all correct answers + distractor words, all scrambled | P0 |
| GM-04 | Grid does NOT change throughout the game | P0 |
| GM-05 | Words in the grid are displayed as plain text (not jumbled letters) | P0 |
| GM-06 | Grid size scales with question count — see table below | P1 |

**Grid size by difficulty:**

| Difficulty | Questions | Grid | Total Cells | Distractors |
|---|---|---|---|---|
| Easy | 10–15 | 4 × 5 | 20 | 5–10 |
| Medium | 15–22 | 5 × 6 | 30 | 8–15 |
| Hard | 22–30 | 6 × 6 | 36 | 6–14 |

### 6.4 Gameplay Loop

| ID | Feature | Priority |
|---|---|---|
| GL-01 | Each question shows: clue type (Synonym/Antonym) + source word | P0 |
| GL-02 | Timer counts down visually; all players see the same timer | P0 |
| GL-03 | Player taps/clicks a word in their grid to mark it as their answer | P0 |
| GL-04 | Only one word can be selected per round | P0 |
| GL-05 | If timer expires with no selection, 0 marks awarded for that round | P0 |
| GL-06 | Player cannot change their answer after the timer ends | P0 |
| GL-07 | No answer feedback is shown during the game (only at the end) | P0 |
| GL-08 | Between questions: 2-second buffer before next question appears | P1 |

### 6.5 Scoring

| ID | Feature | Notes |
|---|---|---|
| SC-01 | Base score for correct answer | 100 points |
| SC-02 | Time bonus | `floor((remaining / total) × 50)` — max 50 extra |
| SC-03 | Streak bonus | +10 per consecutive correct answer, max +50 |
| SC-04 | Wrong answer | 0 points (no penalty) |
| SC-05 | No answer | 0 points |
| SC-06 | Bingo bonus | First player to complete a row/column/diagonal: +200 one-time |
| SC-07 | Final score | Sum of all round scores + bingo bonus |

**Score formula per question:**
```
score = correct ? (100 + floor(remaining_sec / total_sec × 50) + streak_bonus) : 0
```

### 6.6 Post-Game Reveal

| ID | Feature | Priority |
|---|---|---|
| PG-01 | After all rounds: reveal all correct answers on the grid | P0 |
| PG-02 | Each player's grid highlights their correct (green) and wrong (red) marks | P0 |
| PG-03 | For each answer word: show definition + example sentence (LLM-generated) | P0 |
| PG-04 | Global scoreboard shows all players ranked by score | P0 |
| PG-05 | Scoreboard shows: rank, name, score, correct count, streak | P1 |
| PG-06 | Host can share scoreboard as image (future) | P2 |

### 6.7 LLM Integration (via MCP Server)

The LLM service uses an **MCP (Model Context Protocol) server** to interface with the language model. The MCP server exposes structured tools that the Game Engine calls at room creation time.

| ID | Feature | Notes |
|---|---|---|
| LLM-01 | Generate word bank for a session | Called once at game start |
| LLM-02 | Output: question list (clue_type, clue_word, answer, description, example) | Structured JSON |
| LLM-03 | Output: distractor words appropriate to difficulty | Part of same MCP call |
| LLM-04 | Validate output: no duplicate answers, all words fit in grid | Server-side post-processing |
| LLM-05 | Fallback: use pre-seeded word bank if LLM call fails or times out | Graceful degradation |
| LLM-06 | Cache generated word banks by difficulty + question count in Redis | Avoid redundant calls |

**MCP Tool Definition (example):**
```json
{
  "tool": "generate_word_bank",
  "input": {
    "difficulty": "medium",
    "question_count": 20,
    "question_types": ["synonym", "antonym"],
    "grid_size": 30
  }
}
```

---

## 7. Non-Functional Requirements

| Category | Requirement |
|---|---|
| Latency | WebSocket broadcast < 200ms for all players |
| Concurrency | Support 500 simultaneous rooms (20,000 concurrent users) |
| Availability | 99.5% uptime |
| Security | JWT authentication, room code not guessable (6-char alphanumeric = 2.1B combinations) |
| Scalability | Horizontal scaling via stateless Spring Boot services + Redis for shared state |
| Accessibility | WCAG 2.1 AA compliant UI |

---

## 8. Out of Scope (v1.0)

- User accounts / persistent profiles
- Leaderboard across sessions
- Chat / emoji reactions during game
- Custom word lists uploaded by host
- Mobile native app (web-first)
- Monetisation / premium tiers

---

🧠 FINAL TECH STACK (CONFIRMED)
🎮 Frontend (Player Experience Layer)
Core

React.js → main UI engine

Vite → fast build tool

Tailwind CSS → styling

State & Networking

Zustand → lightweight state management

Axios → REST API calls

SockJS + STOMP Client → WebSocket connection

⚙️ Backend (Game Engine)
Core

Spring Boot

Spring Web

Spring WebSocket (STOMP) → real-time gameplay

Security

Spring Security + JWT (optional for MVP)

Data Layer

Spring Data JPA (Hibernate)

🗄️ Database (Structured Brain)
✅ FINAL CHOICE: PostgreSQL

Why this wins:

strong relationships (rooms → players → responses)

reliable scoring queries

consistency (no weird duplicates)

⚡ Cache & Real-Time Performance
Recommended

Redis

Used for:

active rooms

game state (fast access)

session handling

👉 Without Redis → still works
👉 With Redis → scales like a beast 🐆

🤖 AI Layer (Your Smart Question Generator)

LLM API (OpenAI / similar)

Managed via MCP Server

Used for:

generating questions

distractors

explanations

## 9. Risks

| Risk | Likelihood | Mitigation |
|---|---|---|
| LLM API latency delays game start | Medium | Pre-generate and cache word banks; show "Preparing game..." UI |
| WebSocket disconnection mid-game | Medium | Auto-reconnect with session token; resume from current round state in Redis |
| Player submitting answer after timer | Low | Server-side timer is authoritative; client timer is display only |
| Duplicate answers in grid | Low | Post-LLM validation step rejects and retries generation |

---

## 10. Timeline (Suggested)

| Phase | Duration | Deliverable |
|---|---|---|
| Phase 1: Core | 4 weeks | Room management, grid, WebSocket, basic scoring |
| Phase 2: LLM | 2 weeks | MCP integration, LLM question generation, caching |
| Phase 3: Polish | 2 weeks | Post-game reveal, scoreboard, UI animations |
| Phase 4: Testing | 2 weeks | Load testing, anti-cheat, edge cases |

---

┌─────────────────────────────────────────────────────────────────┐
│                        CLIENT LAYER                             │
│          React / Next.js  ·  SockJS + STOMP  ·  Tailwind       │
└───────────────────────────┬─────────────────────────────────────┘
                            │ HTTPS / WSS
┌───────────────────────────▼─────────────────────────────────────┐
│                   API GATEWAY (Spring Cloud)                    │
│            JWT Auth  ·  Rate Limiting  ·  Routing              │
└──┬──────────────┬───────────────┬──────────────┬───────────────┘
   │              │               │              │
┌──▼──┐      ┌───▼────┐     ┌────▼────┐   ┌────▼────────┐
│Room │      │ Game   │     │ Score   │   │ LLM Service │
│Svc  │      │ Engine │     │ Service │   │ (MCP Client)│
└──┬──┘      └───┬────┘     └────┬────┘   └────┬────────┘
   │              │               │              │
   │         ┌────▼──────────────────────────────▼─┐
   │         │        WebSocket Broker (Spring)    │
   │         │     STOMP  ·  Topic fan-out         │
   │         └─────────────────────────────────────┘
   │
┌──▼──────────────────────────────────────────────┐
│                   DATA LAYER                    │
│  PostgreSQL         Redis          Kafka         │
│  (persistent)   (game state)   (event bus)      │
└─────────────────────────────────────────────────┘
                            │
                 ┌──────────▼──────────┐
                 │    MCP SERVER       │
                 │  Claude / GPT-4o    │
                 │  Tool: generate_    │
                 │  word_bank          │
                 └─────────────────────┘



                 PostgreSQL handles all persistent, relational data: users, rooms, game sessions, player marks, scores.
Redis handles all ephemeral, time-sensitive state: active sessions, timers, current question index, player connection status, and LLM-generated word bank cache.



Phase 0: Project Setup & Infrastructure
    ↓
Phase 1: Data Layer (Entities + DB)
    ↓
Phase 2: Room Service (REST APIs)
    ↓
Phase 3: LLM / MCP Integration
    ↓
Phase 4: Game Engine (Core Logic)
    ↓
Phase 5: WebSocket Layer (Real-time)
    ↓
Phase 6: Score Service
    ↓
Phase 7: API Gateway
    ↓
Phase 8: Frontend — Lobby & Grid
    ↓
Phase 9: Frontend — Gameplay & Timer
    ↓
Phase 10: Frontend — Reveal & Scoreboard
    ↓
Phase 11: Testing & Hardening
    ↓
Phase 12: Deployment



*End of PRD*