import { Client } from '@stomp/stompjs'
import SockJS from 'sockjs-client/dist/sockjs.min.js'
import { toast } from 'sonner'
import { useGameStore as game } from '../store/useGameStore'

let current

export function connectRoom(token, code, refresh, start) {
  let rosterTimer
  const client = new Client({
    webSocketFactory: () => new SockJS('/ws'),
    connectHeaders: { Authorization: 'Bearer ' + token },
    reconnectDelay: 2000,
    connectionTimeout: 7000,
    onConnect() {
      if (current !== client) return
      client.subscribe('/topic/room/' + code, () => {
        // Several players can join at once. Coalesce invalidations without delaying indefinitely.
        if (current !== client || rosterTimer) return
        rosterTimer = setTimeout(() => {
          rosterTimer = null
          if (current === client) refresh()
        }, 150 + Math.random() * 150)
      })
      client.subscribe('/topic/game/' + code, frame => {
        if (current !== client) return
        try {
          const event = JSON.parse(frame.body)
          if (event.event === 'GAME_STARTING' && start(event)) return
          if (event.event === 'GAME_END') {
            refresh(false, event)
            return
          }
          if (game.getState().applyPhase(event)) return
        } catch { /* Recover from an invalid event using the authenticated snapshot. */ }
        refresh()
      })
      client.subscribe('/user/queue/receipts', frame => {
        if (current !== client) return
        const result = JSON.parse(frame.body)
        if (result.accepted && game.getState().confirm(result.commandId)) return
        if (game.getState().pending?.commandId === result.commandId && !result.accepted) {
          game.setState({ pending: null })
          toast.error('Selection was not accepted. Refreshing the round.')
        }
        refresh()
      })
      game.setState({ connected: true })
      refresh()
    },
    onWebSocketClose() {
      if (current === client) game.setState({ connected: false })
    },
  })
  current = client
  client.activate()
  return () => {
    clearTimeout(rosterTimer)
    if (current === client) current = null
    client.deactivate()
  }
}

export function submit(code, command) {
  if (!current?.connected) return
  try {
    current.publish({ destination: '/app/game/' + code + '/answer', body: JSON.stringify(command) })
    game.setState({ pending: command })
  } catch {
    toast.error('Connection lost. Please try again.')
  }
}
