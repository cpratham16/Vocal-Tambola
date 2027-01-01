import { useEffect, useState } from 'react'
import { Navigate, Outlet, useParams, useLocation } from 'react-router-dom'
import { toast } from 'sonner'
import { useAuthStore as auth } from '../store/useAuthStore'
import { useGameStore as game } from '../store/useGameStore'
import { useRoomStore as room } from '../store/useRoomStore'
import { connectRoom, submit } from '../services/wsService'
import api from '../services/api'

export default function ProtectedRoute() {
  const { code } = useParams()
  const { pathname } = useLocation()
  const { token, playerId, roomCode } = auth()
  const { connected, syncError } = game()
  const [page, setPage] = useState(null)
  const allowed = token && code === roomCode

  useEffect(() => {
    if (!allowed) return
    let stopped = false
    let busy = false
    let again = false
    let lastSeen = 0
    let lastSync = 0
    const checkPresence = async () => {
      const { data } = await api.post('/rooms/' + code + '/presence')
      if (stopped) return
      lastSeen = Date.now()
      if (data.token) auth.getState().setAuth({ token: data.token, playerId, roomCode: code,
        isHost: room.getState().isHost, displayName: auth.getState().displayName })
      return data
    }
    const refresh = async (light = false, completion) => {
      if (stopped || !navigator.onLine) return
      if (busy) { again = true; return }
      busy = true
      try {
        const current = game.getState().state
        if (completion && current && current.sessionId === completion.sessionId &&
            current.revision + 1 === completion.revision) {
          const { data } = await api.get('/game/' + code + '/results')
          if (stopped) return
          if (data.sessionId === current.sessionId) {
            game.setState({ results: data, pending: null, syncError: false })
            room.getState().setStatus('FINISHED')
            lastSync = Date.now()
            setPage('results')
            return
          }
        }
        if (light === true) {
          const check = await checkPresence()
          if (stopped) return
          const { state } = game.getState()
          if (state && check.status === 'ACTIVE' && check.sessionId === state.sessionId &&
              check.revision <= state.revision && check.playerCount === room.getState().players.length) {
            lastSync = Date.now()
            return
          }
        }
        const { data } = await api.get('/rooms/' + code)
        if (stopped) return
        const me = data.players.find(p => p.playerId === playerId)
        if (!me) { auth.getState().clearAuth(); return }
        room.getState().setRoom({ ...data, isHost: me.isHost })
        const next = data.status === 'FINISHED' ? 'results' : data.status === 'ACTIVE' ? 'game' : 'lobby'
        if (next === 'game') {
          const res = await api.get('/game/' + code + '/state')
          if (stopped) return
          game.getState().snapshot(res.data)
          const { pending, state } = game.getState()
          if (pending && state.localDeadline > Date.now()) submit(code, pending)
        }
        if (next === 'results' && game.getState().results?.sessionId !== data.sessionId) {
          const res = await api.get('/game/' + code + '/results')
          if (stopped) return
          game.setState({ results: res.data })
        }
        lastSync = Date.now()
        game.setState({ syncError: false })
        setPage(next)
        if (next !== 'results' && Date.now() - lastSeen > 20000) await checkPresence()
      } catch (error) {
        if (stopped) return
        if ([401, 403, 404, 410].includes(error.response?.status)) {
          auth.getState().clearAuth()
          toast.error('Room access ended. Join again to continue.')
        } else game.setState({ syncError: true })
      } finally {
        busy = false
        if (again && !stopped) { again = false; refresh() }
      }
    }
    const start = event => {
      if (busy || stopped || !navigator.onLine || game.getState().syncError ||
          !room.getState().players.some(p => p.playerId === playerId) ||
          !game.getState().applyCountdown(event)) return false
      lastSync = Date.now()
      room.getState().setStatus('ACTIVE')
      setPage('game')
      return true
    }
    const stop = connectRoom(token, code, refresh, start)
    refresh()
    // A disconnected tab must disable input even before the socket close arrives.
    const offline = () => game.setState({ syncError: true })
    window.addEventListener('offline', offline)
    // Healthy games advance over STOMP. Poll quickly for a lost transition, receipt or connection.
    const heartbeatMs = 12000 + Math.random() * 8000
    const interval = setInterval(() => {
      const { state, pending, connected, syncError, results } = game.getState()
      const now = Date.now()
      const stale = state && now > state.localDeadline + 500
      const healthy = connected && !syncError && (results || (state && !pending && !stale))
      const delay = results ? 60000 : healthy ? heartbeatMs : 3000
      if (!busy && now - lastSync > delay) refresh(Boolean(healthy && !results))
    }, 900 + Math.random() * 200)
    window.addEventListener('online', refresh)
    return () => {
      stopped = true
      clearInterval(interval)
      window.removeEventListener('online', refresh)
      window.removeEventListener('offline', offline)
      stop()
      game.getState().reset()
      room.getState().reset()
    }
  }, [allowed, token, code, playerId])

  if (!allowed) return <Navigate to="/" replace />
  const target = '/room/' + code + '/' + page
  if (page && pathname !== target) return <Navigate to={target} replace />
  return <>
    {(syncError || !connected) && <p role="status" className="text-center bg-yellow p-2">Reconnecting to the room…</p>}
    {page ? <Outlet /> : <p role="status" className="p-6 text-center">Restoring your room…</p>}
  </>
}
