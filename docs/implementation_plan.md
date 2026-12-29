# WordBingo — Implementation Plan

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Version:** 1.0 | **Status:** Draft | **Last Updated:** 2026-03-18

---

## Goal

Build **WordBingo**, a real-time multiplayer vocabulary-learning game based on Tambola/Bingo mechanics. Players join a shared room, receive an identical word grid, and mark answers to synonym/antonym clues broadcast in real-time. Scores are revealed post-game with explanations.

This plan breaks the work into 13 ordered phases, each building on the last. Every phase has a concrete list of files, endpoints, or components to produce.

---

## Tech Stack Summary

| Layer | Technology |
|---|---|
| Frontend | React + Vite  + Tailwind CSS |
| State Management | Zustand |
| HTTP Client | Axios |
| WebSocket Client | SockJS + STOMP.js |
| Backend | Spring Boot 3.x (Java 17) |
| Real-time | Spring WebSocket (STOMP) |
| Auth | JWT (Spring Security) |
| ORM | Spring Data JPA (Hibernate) |
| Primary DB | PostgreSQL 15 |
| Cache / State | Redis 7 |
| AI Layer | groq API  via MCP Server |
| Event Bus (opt) | Kafka (Phase 11+) |

---

## Phase-by-Phase Plan

---

### Phase 0 — Project Setup & Infrastructure

**Goal:** Mono-repo scaffolding, dev environment, CI baseline.

#### Backend (`/server`)
- Spring Boot project via Spring Initializr
  - Dependencies: Web, WebSocket, Security, JPA, Redis, Lombok, Validation
- `application.properties` — profiles: `dev`, `prod`
- Docker Compose: PostgreSQL + Redis containers
- `.env.example` with all required keys

#### Frontend (`/client`)
- `npm create vite@latest client -- --template react-ts`
- Install: `tailwindcss`, `zustand`, `axios`, `@stomp/stompjs`, `sockjs-client`
- Base folder structure: `src/pages`, `src/components`, `src/store`, `src/hooks`, `src/services`

#### Tooling
- `.gitignore`, `README.md`
- GitHub Actions CI: lint + build on push

---

### Phase 1 — Data Layer (PostgreSQL Entities)

**Goal:** Define all persistent entities and run first migration.

#### Entities (JPA)
| Entity | Key Fields |
|---|---|
| `Room` | `id`, `code` (6-char), `host_player_id`, `status` (LOBBY/ACTIVE/FINISHED), `max_players`, `difficulty`, `question_count`, `time_per_question`, `question_type`, `created_at`, `expires_at` |
| `Player` | `id`, `display_name`, `room_id`, `is_host`, `connected_at` |
| `GameSession` | `id`, `room_id`, `grid` (JSON), `questions` (JSON), `current_round`, `started_at`, `ended_at` |
| `PlayerResponse` | `id`, `session_id`, `player_id`, `round_index`, `selected_word`, `is_correct`, `score_earned`, `streak_at_time`, `answered_at` |
| `PlayerScore` | `id`, `session_id`, `player_id`, `total_score`, `correct_count`, `streak`, `bingo_achieved` |

#### Migrations
- Flyway migration scripts: `V1__init_schema.sql`

---

### Phase 2 — Room Service (REST APIs)

**Goal:** Host can create a room; players can join and list players.

#### Endpoints
| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/rooms` | None | Create room → returns `roomCode`, `playerId` (host), JWT |
| `POST` | `/api/rooms/{code}/join` | None | Join room → returns `playerId`, JWT |
| `GET` | `/api/rooms/{code}` | JWT | Get room state + player list |
| `DELETE` | `/api/rooms/{code}/players/{playerId}` | JWT (host) | Kick player |
| `POST` | `/api/rooms/{code}/start` | JWT (host) | Close lobby, trigger game start |

#### Business Logic
- Room code: 6-char alphanumeric, collision-checked
- Max players enforcement (20/30/40)
- Room stored in PostgreSQL; active room also mirrored to Redis for fast reads
- JWT payload: `{ playerId, roomCode, isHost }`

---

### Phase 3 — LLM / MCP Integration

**Goal:** Generate a structured word bank (questions + grid) using GPT-4o via an MCP server.

#### MCP Server (`/mcp-server`, Node.js)
- Exposes tool: `generate_word_bank`
- Input: `{ difficulty, question_count, question_types[], grid_size }`
- Output: `{ questions: [{ clue_type, clue_word, answer, definition, example }], distractors: string[] }`
- Calls OpenAI API internally

#### Backend Integration
- `LlmService.java` calls MCP server over HTTP
- Post-processing: validate no duplicate answers, all words fit grid
- Retry once on validation failure
- Fallback: load from `/resources/word_banks/{difficulty}_{count}.json` (pre-seeded static files)
- Cache generated word banks in Redis: key = `wbank:{difficulty}:{count}:{type_hash}`, TTL = 1 hour

#### Word Bank JSON Structure
```json
{
  "questions": [
    {
      "round": 1,
      "clue_type": "synonym",
      "clue_word": "Happy",
      "answer": "Jovial",
      "definition": "Cheerful and friendly.",
      "example": "She was in a jovial mood at the party."
    }
  ],
  "distractors": ["Sullen", "Morose", "Pensive"]
}
```

---

### Phase 4 — Game Engine (Core Logic)

**Goal:** Build the stateful game controller — round sequencing, timer, answer evaluation.

#### Components
- `GameEngine.java` — orchestrates phases: WAITING → ROUND_ACTIVE → ROUND_END → GAME_END
- `RoundTimer.java` — server-side countdown using `ScheduledExecutorService`
- `GridBuilder.java` — shuffles answer words + distractors into N×M grid
- `ScoringEngine.java` — implements full scoring formula (base + time bonus + streak + bingo)

#### Game State in Redis
```
game:{roomCode}:state       → { phase, currentRound, gridJson, questionsJson }
game:{roomCode}:timer       → TTL key (expires = round timer)
game:{roomCode}:responses   → hash { playerId → selectedWord }
game:{roomCode}:scores      → sorted set { playerId → totalScore }
```

#### Round Flow
1. Load next question from `gameState.questions[currentRound]`
2. Broadcast `QUESTION_START` via WebSocket
3. Start server-side timer; broadcast countdown tick every second
4. On timer expiry OR all players answered → evaluate all responses
5. Persist `PlayerResponse` rows to PostgreSQL
6. Broadcast `ROUND_END` with correct answer (no individual reveal yet)
7. 2-second buffer → next round or `GAME_END`

---

### Phase 5 — WebSocket Layer (Real-time)

**Goal:** Bidirectional STOMP messaging between server and all clients in a room.

#### STOMP Topics (Server → Client broadcast)
| Topic | Event | Payload |
|---|---|---|
| `/topic/room/{code}` | `PLAYER_JOINED` | `{ playerId, displayName, playerCount }` |
| `/topic/room/{code}` | `PLAYER_LEFT` | `{ playerId }` |
| `/topic/room/{code}` | `GAME_STARTING` | `{ grid, countdown: 5 }` |
| `/topic/game/{code}` | `QUESTION_START` | `{ round, clueType, clueWord, totalSec }` |
| `/topic/game/{code}` | `TIMER_TICK` | `{ remaining }` |
| `/topic/game/{code}` | `ROUND_END` | `{ correctAnswer, roundScores }` |
| `/topic/game/{code}` | `BINGO` | `{ playerId, displayName }` |
| `/topic/game/{code}` | `GAME_END` | `{ finalScores[], revealData[] }` |

#### STOMP Queues (Client → Server)
| Destination | Action | Payload |
|---|---|---|
| `/app/game/{code}/answer` | Submit answer | `{ playerId, selectedWord, answeredAt }` |

#### Spring Config
- `WebSocketConfig.java` — enable STOMP, `/ws` endpoint with SockJS fallback
- `GameController.java` — `@MessageMapping` for answer submission
- `SimpMessagingTemplate` for server-push broadcasts
- JWT validation on WebSocket handshake via `ChannelInterceptor`

---

### Phase 6 — Score Service

**Goal:** Calculate, persist, and broadcast scores after each round and at game end.

#### `ScoringEngine.java`
```
per-round score = correct ? (100 + floor(remaining/total × 50) + streak_bonus) : 0
streak_bonus = min(streak × 10, 50)
bingo_bonus = 200 (one-time, first player to complete row/col/diagonal)
final_score = Σ round_scores + bingo_bonus
```

#### Bingo Detection
- After each correct mark: check if player's correct answers cover any row/column/diagonal of the grid
- Grid positions tracked in `game:{roomCode}:marks:{playerId}` (Redis set of grid indices)
- First player to complete → broadcast `BINGO` event → award 200 bonus

#### Post-game
- Persist final `PlayerScore` rows to PostgreSQL
- Build `revealData[]`: for each grid cell → `{ word, wasAnswer, roundIndex, definition, example }`
- Broadcast `GAME_END` with full reveal payload

---

### Phase 7 — API Gateway (Spring Cloud Gateway)

**Goal:** Single entry point for all HTTP and WebSocket traffic.

#### Routes
| Route | Target |
|---|---|
| `/api/rooms/**` | Room Service |
| `/api/game/**` | Game Engine |
| `/ws/**` | WebSocket Broker |

#### Cross-cutting Concerns
- JWT validation filter
- Rate limiting: 60 req/min per IP
- CORS configuration
- Request logging

---

### Phase 8 — Frontend: Lobby & Grid Display

**Goal:** Players can create/join rooms, see the lobby, and view their grid.

#### Pages / Routes
| Route | Component | Description |
|---|---|---|
| `/` | `HomePage` | Create room / Join room CTAs |
| `/room/:code/lobby` | `LobbyPage` | Player list, host controls, game config |
| `/room/:code/game` | `GamePage` | Grid + current question + timer |
| `/room/:code/results` | `ResultsPage` | Scoreboard + post-game reveal |

#### Key Components
- `RoomCreateForm` — difficulty, question count, timer, type selectors
- `JoinForm` — room code + display name input
- `PlayerList` — live list with host badge and kick button (host only)
- `WordGrid` — N×M responsive grid of clickable word tiles
- `GridCell` — individual word tile with idle/selected/correct/incorrect states

#### Zustand Stores
- `useRoomStore` — roomCode, players, isHost, config
- `useGameStore` — grid, questions, currentRound, selectedWord, scores
- `useConnectionStore` — WebSocket connection status

---

### Phase 9 — Frontend: Gameplay & Timer

**Goal:** Real-time question display, countdown timer, and answer selection.

#### Components
- `QuestionBanner` — shows clue type badge + source word, animates in per round
- `CountdownTimer` — circular progress ring, color shifts red at <5 sec
- `AnswerFeedback` — subtly highlights selected cell (no correctness reveal)
- `RoundEndOverlay` — 2-second overlay with correct answer word before next round

#### WebSocket Integration (`useGameSocket.ts`)
- Subscribe to `/topic/game/{code}` on mount
- Dispatch actions to `useGameStore` on each event
- Send answer on cell click via `/app/game/{code}/answer`
- Handle disconnect → show reconnection toast → attempt reconnect

#### State Machine (client-side)
```
IDLE → LOBBY → COUNTDOWN → ROUND_ACTIVE → ROUND_END → (loop) → GAME_END
```

---

### Phase 10 — Frontend: Reveal & Scoreboard

**Goal:** Full post-game reveal with definitions and final rankings.

#### Components
- `ScoreboardTable` — rank, avatar/initial, name, score, correct count, streak, bingo badge
- `RevealGrid` — grid with cells colored green (correct picked) / red (wrong picked) / amber (not picked but was answer)
- `WordDefinitionCard` — word, part of speech, definition, example sentence (expandable)
- `ShareButton` — copy scoreboard link / screenshot (P2, placeholder for now)

#### UX Details
- Confetti animation for top-3 players
- Animated score counter on `ScoreboardTable`
- Click any grid cell to expand its `WordDefinitionCard`

---

### Phase 11 — Testing & Hardening

#### Backend Tests
- Unit tests: `ScoringEngineTest`, `GridBuilderTest`, `LlmServiceTest` (mocked)
- Integration tests: `RoomControllerIT`, `GameFlowIT` (TestContainers with PostgreSQL + Redis)
- WebSocket test: `StompClientIT` — simulate 5 clients, verify event broadcast order

#### Frontend Tests
- Component tests: `WordGrid`, `CountdownTimer` (Vitest + React Testing Library)
- E2E: Playwright — create room → join → play through 3 rounds → check scoreboard

#### Load Testing
- k6 script: 500 concurrent rooms, 20 players each, measure WebSocket fan-out latency (target <200ms)

#### Hardening
- Server-side timer authority — reject client answers after deadline
- Input validation on all REST inputs (Jakarta Bean Validation)
- Anti-flood: max 1 answer submission per player per round (idempotency key)

---

### Phase 12 — Deployment

#### Target
- Backend: Docker image → Railway / Render / AWS EC2
- Frontend: Vercel / Netlify
- PostgreSQL: Railway PostgreSQL / Supabase
- Redis: Upstash Redis

#### Docker
- `Dockerfile` for Spring Boot (multi-stage, JRE 17 slim)
- `docker-compose.yml` for local full-stack dev
- Environment variables via `.env` (never committed)

#### CI/CD
- GitHub Actions:
  - `test.yml`: run tests on PR
  - `deploy-backend.yml`: build + push Docker image on merge to `main`
  - `deploy-frontend.yml`: Vercel deploy on merge to `main`

---

## File & Folder Structure

```
vocab-tambola/
├── client/                    # React + Vite frontend
│   ├── src/
│   │   ├── pages/
│   │   ├── components/
│   │   ├── store/
│   │   ├── hooks/
│   │   ├── services/
│   │   └── types/
│   └── vite.config.ts
├── server/                    # Spring Boot backend
│   └── src/main/java/com/wordbingo/
│       ├── config/
│       ├── controller/
│       ├── service/
│       ├── engine/
│       ├── entity/
│       ├── repository/
│       ├── dto/
│       └── util/
├── mcp-server/                # Node.js MCP tool server
│   └── src/
│       ├── tools/
│       └── index.ts
├── docs/                      # Planning & reference docs
│   ├── prd.md
│   ├── implementation_plan.md  ← this file
│   ├── architecture.md
│   ├── db_schema.md
│   ├── api_contracts.md
│   ├── websocket_events.md
│   └── frontend_components.md
├── docker-compose.yml
└── README.md
```

---

## Risks & Mitigations

| Risk | Mitigation |
|---|---|
| LLM latency on game start | Pre-generate + Redis cache; "Preparing…" UI; static fallback |
| WebSocket disconnect mid-game | Auto-reconnect with JWT; Redis game state survives restarts |
| Timer drift (client vs server) | Server timer is authoritative; client only displays countdown |
| Duplicate answers in grid | LLM output validated server-side; retry once; fallback bank |
| Redis unavailable | Graceful degradation: store game state in-memory (single instance) |

---

*End of Implementation Plan*
