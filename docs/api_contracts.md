# WordBingo — REST API Contracts

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Base URL:** `http://localhost:8080/api` (dev) | **Auth:** Bearer JWT

---

## Authentication

JWT is issued on room creation or join. Pass as:
```
Authorization: Bearer <token>
```
JWT payload: `{ "playerId": "uuid", "roomCode": "AX7K2P", "isHost": true, "exp": 1234567890 }`

---

## Room APIs

### `POST /api/rooms` — Create Room

Creates a new room and returns host credentials.

**Request Body:**
```json
{
  "hostDisplayName": "Rohan",
  "maxPlayers": 30,
  "difficulty": "MEDIUM",
  "questionCount": 20,
  "timePerQuestion": 20,
  "questionType": "MIXED"
}
```

**Response `201 Created`:**
```json
{
  "roomCode": "AX7K2P",
  "playerId": "uuid",
  "isHost": true,
  "token": "eyJhbGci..."
}
```

**Validation:**
- `maxPlayers`: 20 | 30 | 40
- `difficulty`: EASY | MEDIUM | HARD
- `questionCount`: 10 | 15 | 20 | 25 | 30
- `timePerQuestion`: 10 | 15 | 20 | 25
- `questionType`: SYNONYM | ANTONYM | MIXED

---

### `POST /api/rooms/{code}/join` — Join Room

**Request Body:**
```json
{
  "displayName": "Priya"
}
```

**Response `200 OK`:**
```json
{
  "roomCode": "AX7K2P",
  "playerId": "uuid",
  "isHost": false,
  "token": "eyJhbGci..."
}
```

**Error Cases:**
| HTTP | Code | Reason |
|---|---|---|
| 404 | `ROOM_NOT_FOUND` | Code doesn't exist |
| 409 | `ROOM_FULL` | Max players reached |
| 409 | `GAME_ALREADY_STARTED` | Room is ACTIVE |
| 400 | `INVALID_NAME` | Name blank or >30 chars |

---

### `GET /api/rooms/{code}` — Get Room State

**Auth:** Required

**Response `200 OK`:**
```json
{
  "roomCode": "AX7K2P",
  "status": "LOBBY",
  "difficulty": "MEDIUM",
  "questionCount": 20,
  "timePerQuestion": 20,
  "questionType": "MIXED",
  "maxPlayers": 30,
  "players": [
    { "playerId": "uuid", "displayName": "Rohan", "isHost": true },
    { "playerId": "uuid", "displayName": "Priya", "isHost": false }
  ]
}
```

---

### `DELETE /api/rooms/{code}/players/{playerId}` — Kick Player

**Auth:** Required (host only)

**Response `204 No Content`**

**Error Cases:**
| HTTP | Code | Reason |
|---|---|---|
| 403 | `NOT_HOST` | Caller is not the host |
| 404 | `PLAYER_NOT_FOUND` | Player not in room |
| 400 | `CANNOT_KICK_HOST` | Trying to kick yourself |

---

### `POST /api/rooms/{code}/start` — Start Game

**Auth:** Required (host only)

Triggers: LLM word bank generation → grid build → GAME_STARTING broadcast.

**Response `200 OK`:**
```json
{
  "sessionId": "uuid",
  "message": "Game starting"
}
```

**Error Cases:**
| HTTP | Code | Reason |
|---|---|---|
| 403 | `NOT_HOST` | Not the host |
| 400 | `NOT_ENOUGH_PLAYERS` | Fewer than 2 players |
| 409 | `ALREADY_STARTED` | Room is not in LOBBY status |

---

## Game APIs

### `GET /api/game/{code}/state` — Get Current Game State

Used for reconnection recovery.

**Auth:** Required

**Response `200 OK`:**
```json
{
  "sessionId": "uuid",
  "phase": "ROUND_ACTIVE",
  "currentRound": 3,
  "totalRounds": 20,
  "grid": [["Jovial", "Sullen", ...], ...],
  "currentQuestion": {
    "round": 3,
    "clueType": "SYNONYM",
    "clueWord": "Happy",
    "totalSec": 20,
    "remaining": 12
  },
  "myScore": 350,
  "mySelectedWord": null
}
```

---

### `GET /api/game/{code}/results` — Get Final Results

Available only after game ends.

**Auth:** Required

**Response `200 OK`:**
```json
{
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
      "example": "She was in a jovial mood."
    }
  ]
}
```

---

## Error Response Format

All errors return:
```json
{
  "error": "ERROR_CODE",
  "message": "Human readable description",
  "timestamp": "2026-03-18T03:42:16Z"
}
```

---

*End of API Contracts*
