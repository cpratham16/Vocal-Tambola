# WordBingo — WebSocket Events Reference

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Protocol:** STOMP over SockJS | **Endpoint:** `ws://localhost:8080/ws`

---

## Connection

```javascript
const client = new Client({
  webSocketFactory: () => new SockJS('/ws'),
  connectHeaders: { Authorization: `Bearer ${token}` }
});
client.activate();
```

JWT is validated on handshake via Spring `ChannelInterceptor`. Invalid JWTs → connection refused.

---

## Subscription Topics (Server → Client)

### `/topic/room/{code}` — Lobby Events

Subscribe during the lobby phase to receive player list updates.

#### Event: `PLAYER_JOINED`
Broadcast when a new player joins.
```json
{
  "event": "PLAYER_JOINED",
  "playerId": "uuid",
  "displayName": "Priya",
  "playerCount": 5
}
```

#### Event: `PLAYER_LEFT`
Broadcast when a player disconnects or is kicked.
```json
{
  "event": "PLAYER_LEFT",
  "playerId": "uuid",
  "reason": "KICKED"
}
```
`reason`: `DISCONNECTED` | `KICKED`

#### Event: `PLAYER_KICKED`
Sent only to the kicked player (via `/queue/player/{playerId}`):
```json
{
  "event": "PLAYER_KICKED"
}
```

---

### `/topic/game/{code}` — Gameplay Events

Subscribe when transitioning to the game phase.

#### Event: `GAME_STARTING`
Sent 5 seconds before round 1.
```json
{
  "event": "GAME_STARTING",
  "sessionId": "uuid",
  "grid": [["Jovial", "Sullen", "Morose"], ["Pensive", "Elated", "Gloomy"]],
  "gridRows": 5,
  "gridCols": 6,
  "totalRounds": 20,
  "countdownSec": 5
}
```

#### Event: `QUESTION_START`
Sent at the start of each round.
```json
{
  "event": "QUESTION_START",
  "round": 1,
  "clueType": "SYNONYM",
  "clueWord": "Happy",
  "totalSec": 20
}
```

#### Event: `TIMER_TICK`
Sent every second during a round. Client uses this as authoritative time.
```json
{
  "event": "TIMER_TICK",
  "round": 1,
  "remaining": 18
}
```

#### Event: `ROUND_END`
Sent when round timer expires or all players have answered.
```json
{
  "event": "ROUND_END",
  "round": 1,
  "correctAnswer": "Jovial",
  "roundResults": [
    {
      "playerId": "uuid",
      "displayName": "Priya",
      "selectedWord": "Jovial",
      "isCorrect": true,
      "scoreEarned": 145,
      "totalScore": 145
    }
  ]
}
```
> Note: Per PRD GL-07, correctness is not revealed per player during the game. `roundResults` shows scores earned without tagging correct/wrong for other players. Individual player can see their own `isCorrect`.

#### Event: `BINGO`
Broadcast when a player completes a row, column, or diagonal.
```json
{
  "event": "BINGO",
  "playerId": "uuid",
  "displayName": "Priya",
  "bonusAwarded": 200
}
```
Only the first player to achieve bingo gets the event/bonus.

#### Event: `GAME_END`
Sent after all rounds complete.
```json
{
  "event": "GAME_END",
  "scores": [
    {
      "rank": 1,
      "playerId": "uuid",
      "displayName": "Rohan",
      "totalScore": 1850,
      "correctCount": 16,
      "maxStreak": 8,
      "bingoAchieved": true
    }
  ],
  "revealData": [
    {
      "gridIndex": [0, 0],
      "word": "Jovial",
      "wasAnswer": true,
      "roundIndex": 1,
      "definition": "Cheerful and friendly.",
      "example": "She was in a jovial mood at the party."
    }
  ]
}
```

---

## Application Destinations (Client → Server)

### `/app/game/{code}/answer` — Submit Answer

```json
{
  "playerId": "uuid",
  "selectedWord": "Jovial",
  "answeredAt": "2026-03-18T03:42:16.000Z"
}
```

**Server behavior:**
- Validates round is still ACTIVE
- Idempotent: if player already submitted for this round, silently drops duplicate
- Stores in Redis `game:{code}:responses` hash

---

## Personal Queue (Server → specific Client)

### `/queue/player/{playerId}` — Personal Events

| Event | Trigger |
|---|---|
| `PLAYER_KICKED` | Host kicks this player |
| `RECONNECT_STATE` | Player reconnects mid-game → sent full current state |

#### Event: `RECONNECT_STATE`
```json
{
  "event": "RECONNECT_STATE",
  "phase": "ROUND_ACTIVE",
  "currentRound": 5,
  "grid": [["Jovial", ...]],
  "currentQuestion": { "clueType": "SYNONYM", "clueWord": "Happy", "totalSec": 20, "remaining": 8 },
  "myScore": 450,
  "myAnsweredThisRound": false
}
```

---

## Client State Machine

```
IDLE
  │ connect + subscribe /topic/room/{code}
  ▼
LOBBY
  │ receive GAME_STARTING
  ▼
COUNTDOWN (5 sec)
  │ auto-transition
  ▼
ROUND_ACTIVE  ◄─────────────────────────┐
  │ receive ROUND_END                   │
  ▼                                     │
ROUND_END (2-sec buffer)                │
  │ if more rounds ─────────────────────┘
  │ if last round
  ▼
GAME_END
```

---

*End of WebSocket Events Reference*
