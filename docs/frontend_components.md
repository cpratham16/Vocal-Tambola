# WordBingo — Frontend Component Tree

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Stack:** React + Vite + TypeScript + Tailwind CSS + Zustand | **Last Updated:** 2026-03-18

---

## Page Routes

| Route | Page Component | Auth |
|---|---|---|
| `/` | `HomePage` | None |
| `/room/:code/lobby` | `LobbyPage` | JWT |
| `/room/:code/game` | `GamePage` | JWT |
| `/room/:code/results` | `ResultsPage` | JWT |

---

## Component Tree

```
App
├── Router
│   ├── HomePage
│   │   ├── HeroSection
│   │   ├── CreateRoomForm
│   │   │   ├── DifficultySelector
│   │   │   ├── QuestionCountSelector
│   │   │   ├── TimerSelector
│   │   │   └── QuestionTypeSelector
│   │   └── JoinRoomForm
│   │       ├── RoomCodeInput
│   │       └── DisplayNameInput
│   │
│   ├── LobbyPage
│   │   ├── RoomCodeDisplay          (copyable badge)
│   │   ├── GameConfigSummary        (read-only for players)
│   │   ├── PlayerList
│   │   │   └── PlayerCard[]         (name, host badge, kick button)
│   │   ├── WaitingIndicator         (animated, shown to players)
│   │   └── StartGameButton          (host only, disabled if <2 players)
│   │
│   ├── GamePage
│   │   ├── GameHeader
│   │   │   ├── RoundCounter         ("Round 3 / 20")
│   │   │   └── MyScoreDisplay
│   │   ├── QuestionBanner
│   │   │   ├── ClueTypeBadge        (SYNONYM / ANTONYM pill)
│   │   │   └── ClueWordDisplay      (large animated text)
│   │   ├── CountdownTimer           (circular ring, color shift at <5s)
│   │   ├── WordGrid
│   │   │   └── GridCell[]           (states: idle/selected/locked)
│   │   ├── RoundEndOverlay          (2-sec, shows correct answer word)
│   │   └── ConnectionStatusToast    (reconnecting...)
│   │
│   └── ResultsPage
│       ├── WinnerAnnouncement       (confetti + top-3 podium)
│       ├── ScoreboardTable
│       │   └── ScoreboardRow[]      (rank, name, score, correct, streak, 🎯 bingo)
│       ├── RevealGrid
│       │   └── RevealCell[]         (green/red/amber colored)
│       └── WordDefinitionPanel
│           └── WordDefinitionCard[] (expandable: word, definition, example)
│
└── Shared
    ├── LoadingSpinner
    ├── ErrorBanner
    ├── Toast
    └── ProtectedRoute               (checks JWT, redirects to / if invalid)
```

---

## Zustand Stores

### `useRoomStore`
```typescript
interface RoomStore {
  roomCode: string | null;
  players: Player[];
  isHost: boolean;
  config: GameConfig;          // difficulty, questionCount, etc.
  status: 'LOBBY' | 'ACTIVE' | 'FINISHED';
  // Actions
  setRoom: (room: RoomState) => void;
  addPlayer: (player: Player) => void;
  removePlayer: (playerId: string) => void;
}
```

### `useGameStore`
```typescript
interface GameStore {
  sessionId: string | null;
  grid: string[][];            // N×M word grid
  questions: Question[];
  currentRound: number;
  phase: GamePhase;            // COUNTDOWN | ROUND_ACTIVE | ROUND_END | GAME_END
  currentQuestion: Question | null;
  timerRemaining: number;
  selectedWord: string | null; // player's pick for current round
  myScore: number;
  scores: PlayerScore[];       // running leaderboard
  revealData: RevealCell[];    // populated at GAME_END
  // Actions
  setGrid: (grid: string[][]) => void;
  setQuestion: (q: Question, totalSec: number) => void;
  selectWord: (word: string) => void;
  tickTimer: (remaining: number) => void;
  applyRoundEnd: (result: RoundEndPayload) => void;
  applyGameEnd: (result: GameEndPayload) => void;
}
```

### `useConnectionStore`
```typescript
interface ConnectionStore {
  status: 'DISCONNECTED' | 'CONNECTING' | 'CONNECTED' | 'RECONNECTING';
  client: Client | null;       // STOMP client
  // Actions
  connect: (token: string, roomCode: string) => void;
  disconnect: () => void;
  sendAnswer: (word: string) => void;
}
```

---

## Custom Hooks

| Hook | Purpose |
|---|---|
| `useGameSocket(roomCode, token)` | Manages STOMP connection lifecycle, subscribes to topics, dispatches to stores |
| `useRoundTimer(totalSec, remaining)` | Drives local animation from TIMER_TICK events |
| `useBingoDetection(grid, correctMarks)` | Client-side bingo detection for UI highlight (server is authoritative) |
| `useRoomCode()` | Reads `:code` from URL params + validates format |

---

## GridCell States

| State | Description | Visual |
|---|---|---|
| `idle` | Not selected, no answer yet | Default tile bg |
| `selected` | Player clicked this round | Blue ring / glow |
| `locked-selected` | Timer ended, selection frozen | Solid blue |
| `correct` | Post-game: was a valid answer, player picked | Green bg |
| `wrong` | Post-game: player picked but was wrong | Red bg |
| `missed` | Post-game: was an answer but player didn't pick | Amber bg |
| `distractor` | Post-game: not an answer, not picked | Muted / unchanged |

---

## Key UX Flows

### 1. Create & Join Flow
```
/ → fill CreateRoomForm → POST /api/rooms → redirect to /room/:code/lobby
/ → fill JoinRoomForm → POST /api/rooms/:code/join → redirect to /room/:code/lobby
```

### 2. Game Start Flow
```
LobbyPage: host clicks "Start Game"
→ POST /api/rooms/:code/start
→ WS: GAME_STARTING received by all clients
→ All redirect to /room/:code/game
→ 5-second countdown → Round 1 begins
```

### 3. Answer Flow
```
GamePage: player sees QUESTION_START
→ Timer ticks via TIMER_TICK events
→ Player clicks GridCell → selectedWord set in store
→ STOMP /app/game/{code}/answer sent
→ ROUND_END received → RoundEndOverlay shows for 2s
→ Next QUESTION_START → repeat
```

### 4. Game End Flow
```
GAME_END received
→ All clients redirect to /room/:code/results
→ ResultsPage renders ScoreboardTable + RevealGrid
→ Confetti for top-3
→ Click any grid cell → expand WordDefinitionCard
```

---

## Responsive Design Notes

- **Mobile first**: grid cells minimum 44×44px (WCAG touch target)
- **Grid layout**: CSS Grid, auto-resize columns based on count
- **CountdownTimer**: SVG circle, scales to container
- **ScoreboardTable**: horizontally scrollable on mobile
- **Tailwind breakpoints**: `sm` (640px), `md` (768px), `lg` (1024px)

---

*End of Frontend Component Tree*
