import { Client } from '@stomp/stompjs'
import SockJS from 'sockjs-client/dist/sockjs.min.js'
import { toast } from 'sonner'
import { useGameStore as game } from '../store/useGameStore'

let current

export function connectRoom(token, code, refresh) {
  const client = new Client({
    webSocketFactory: () => new SockJS('/ws'),
    connectHeaders: { Authorization: 'Bearer ' + token },
    reconnectDelay: 2000,
    connectionTimeout: 7000,
    onConnect() {
      if (current !== client) return
      client.subscribe('/topic/room/' + code, refresh)
      client.subscribe('/topic/game/' + code, refresh)
      client.subscribe('/user/queue/receipts', frame => {
        if (current !== client) return
        const result = JSON.parse(frame.body)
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
