# WordBingo — System Architecture

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Version:** 1.0 | **Last Updated:** 2026-03-18

---

## High-Level Architecture Diagram

```
┌─────────────────────────────────────────────────────────────────┐
│                         BROWSER (Client)                        │
│       React + Vite + Tailwind · Zustand · SockJS + STOMP        │
└──────────────────────┬──────────────────────────────────────────┘
                       │ HTTPS / WSS
┌──────────────────────▼──────────────────────────────────────────┐
│                   API GATEWAY (Spring Cloud)                     │
│           JWT Auth · Rate Limiting · CORS · Routing             │
└────┬─────────────────┬──────────────────┬───────────────────────┘
     │                 │                  │
┌────▼────┐      ┌─────▼──────┐     ┌────▼──────────┐
│  Room   │      │   Game     │     │  LLM Service  │
│ Service │      │  Engine    │     │ (MCP Client)  │
└────┬────┘      └─────┬──────┘     └────┬──────────┘
     │                 │                  │
     │           ┌─────▼──────────────────▼─┐
     │           │  WebSocket Broker (STOMP) │
     │           │  Topic fan-out per room   │
     │           └───────────────────────────┘
     │
┌────▼─────────────────────────────────────────────┐
│                    DATA LAYER                     │
│  PostgreSQL (persistent)  ·  Redis (live state)   │
└──────────────────────────────────────────────────┘
                            │
                 ┌──────────▼──────────┐
                 │    MCP SERVER       │
                 │  Node.js + OpenAI   │
                 │  Tool: generate_    │
                 │  word_bank          │
                 └─────────────────────┘
```

---

## Service Responsibilities

### 1. Room Service
- Create / join / validate rooms
- Manage player list (join, kick, host)
- Trigger game start → delegates to Game Engine
- Persists `Room` + `Player` to PostgreSQL
- Mirrors active room to Redis for fast reads

### 2. Game Engine
- Owns the full game lifecycle: WAITING → ROUND_ACTIVE → ROUND_END → GAME_END
- Manages server-side round timers (`ScheduledExecutorService`)
- Builds and distributes the word grid
- Evaluates answers and computes per-round scores
- Orchestrates bingo detection
- Reads/writes game state to Redis; persists final data to PostgreSQL

### 3. LLM Service (MCP Client)
- Called once per game session at start
- Sends `generate_word_bank` request to MCP Server
- Validates response (no duplicates, fits grid)
- Caches in Redis (`wbank:{difficulty}:{count}:{typeHash}`)
- Falls back to static JSON word banks on failure

### 4. WebSocket Broker
- Spring's in-memory STOMP broker
- Topics: `/topic/room/{code}`, `/topic/game/{code}`
- Application destinations: `/app/game/{code}/answer`
- JWT validated on handshake

### 5. MCP Server (separate Node.js process)
- Wraps OpenAI GPT-4o
- Exposes `generate_word_bank` tool
- Returns structured JSON (questions + distractors)
- Called by LLM Service over HTTP

---

## Data Flow: Game Start

```
Host clicks "Start"
  → POST /api/rooms/{code}/start
  → Room Service validates (min 2 players)
  → LLM Service: check Redis cache
      → Cache hit: use cached word bank
      → Cache miss: call MCP Server → GPT-4o → validate → cache
  → Game Engine: build grid
  → Broadcast GAME_STARTING { grid } via WebSocket
  → Start Round 1
```

## Data Flow: Answer Submission

```
Player clicks grid cell
  → STOMP /app/game/{code}/answer { playerId, selectedWord, answeredAt }
  → GameController receives message
  → Check: round is still ACTIVE, player hasn't already answered
  → Store in Redis: game:{code}:responses hash
  → (timer expiry or all players answered) → evaluate all responses
  → Compute scores → persist PlayerResponse to PostgreSQL
  → Broadcast ROUND_END { correctAnswer, roundScores }
```

---

## State Management Split

| State | Store | Why |
|---|---|---|
| Active rooms | Redis | Fast existence checks |
| Player list | Redis (mirror) + PostgreSQL | Fast WebSocket checks + durability |
| Game state (phase, round, grid) | Redis | Sub-millisecond access during gameplay |
| Round responses | Redis hash | Collected until round end |
| Player scores (running) | Redis sorted set | Live leaderboard projection |
| Final scores | PostgreSQL | Persistent post-game |
| Player responses (history) | PostgreSQL | Analytics, post-game reveal |
| LLM word bank cache | Redis (1-hr TTL) | Avoid redundant API calls |

---

## Security Model

| Concern | Solution |
|---|---|
| Authentication | JWT (HS256, signed with server secret) |
| JWT payload | `{ playerId, roomCode, isHost, exp }` |
| WebSocket auth | JWT passed as query param on SockJS handshake → validated in `ChannelInterceptor` |
| Host-only actions | Checked in service layer: `player.isHost` must be true |
| Kick abuse | Only host can kick; host cannot kick themselves |
| Answer after timer | Server-side timer is authoritative; late answers silently dropped |
| Room code guessing | 6-char alphanumeric = ~2.1B combinations; rate-limited join attempts |

---

## Scalability Notes

- **Stateless backend**: all shared state in Redis → horizontal scaling ready
- **WebSocket fan-out**: Spring's in-memory broker (MVP); swap for Redis Pub/Sub broker for multi-instance
- **LLM caching**: Redis cache with 1-hr TTL cuts OpenAI API calls drastically for popular configs
- **Room expiry**: Redis TTL on room keys auto-clean inactive rooms

---

*End of Architecture Document*
