import { Client } from '@stomp/stompjs'
import SockJS from 'sockjs-client/dist/sockjs.min.js'
import { useGameStore } from '../store/useGameStore'
import { useRoomStore } from '../store/useRoomStore'
import { toast } from 'sonner'

let stompClient = null

export const wsService = {
    connect(token, roomCode, navigate) {
        if (stompClient?.active) return

        stompClient = new Client({
            webSocketFactory: () => new SockJS('/ws'),
            connectHeaders: { Authorization: `Bearer ${token}` },
            reconnectDelay: 3000,

            onConnect: () => {
                console.log('[WS] Connected')

                // Subscribe to room-level events (lobby)
                stompClient.subscribe(`/topic/room/${roomCode}`, (msg) => {
                    const payload = JSON.parse(msg.body)
                    wsService._handleRoomEvent(payload)
                })

                // Subscribe to game-level events
                stompClient.subscribe(`/topic/game/${roomCode}`, (msg) => {
                    const payload = JSON.parse(msg.body)
                    wsService._handleGameEvent(payload, roomCode, navigate)
                })
            },

            onDisconnect: () => {
                console.log('[WS] Disconnected')
            },

            onStompError: (frame) => {
                console.error('[WS] STOMP error', frame)
                toast.error('Connection error — retrying...')
            },
        })

        stompClient.activate()
    },

    disconnect() {
        stompClient?.deactivate()
        stompClient = null
    },

    sendAnswer(roomCode, playerId, selectedWord) {
        if (!stompClient?.active) return
        stompClient.publish({
            destination: `/app/game/${roomCode}/answer`,
            body: JSON.stringify({
                playerId,
                selectedWord,
                answeredAt: new Date().toISOString(),
            }),
        })
    },

    _handleRoomEvent(payload) {
        const { addPlayer, removePlayer } = useRoomStore.getState()
        switch (payload.event) {
            case 'PLAYER_JOINED':
                addPlayer({ playerId: payload.playerId, displayName: payload.displayName, isHost: false })
                toast(`${payload.displayName} joined the room`)
                break
            case 'PLAYER_LEFT':
                removePlayer(payload.playerId)
                toast(`A player left the room`)
                break
            case 'PLAYER_KICKED':
                toast.error('You were removed from the room')
                window.location.href = '/'
                break
            default:
                break
        }
    },

    _handleGameEvent(payload, roomCode, navigate) {
        const { setGrid, startRound, tickTimer, applyRoundEnd, applyGameEnd, setNextRoundCountdown } =
            useGameStore.getState()

        switch (payload.event) {
            case 'GAME_STARTING':
                setGrid(payload.sessionId, payload.grid, payload.gridRows, payload.gridCols, payload.totalRounds)
                navigate(`/room/${roomCode}/game`)
                break
            case 'QUESTION_START':
                startRound(payload.round, {
                    clueType: payload.clueType,
                    clueWord: payload.clueWord,
                }, payload.totalSec)
                break
            case 'TIMER_TICK':
                tickTimer(payload.remaining)
                break
            case 'ROUND_END':
                applyRoundEnd(payload)
                break
            case 'NEXT_ROUND_COUNTDOWN':
                setNextRoundCountdown(payload.nextRoundIn)
                break
            case 'BINGO':
                toast.success(`🎉 ${payload.displayName} got BINGO! +${payload.bonusAwarded}pts`)
                break
            case 'GAME_END':
                applyGameEnd(payload)
                navigate(`/room/${roomCode}/results`)
                break
            default:
                break
        }
    },
}
