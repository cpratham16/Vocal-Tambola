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
    const refresh = async () => {
      if (stopped || !navigator.onLine) return
      if (busy) { again = true; return }
      busy = true
      try {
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
        game.setState({ syncError: false })
        setPage(next)
        if (next !== 'results' && Date.now() - lastSeen > 20000) {
          lastSeen = Date.now()
          const response = await api.post('/rooms/' + code + '/presence')
          if (!stopped && response.data.token) {
            auth.getState().setAuth({ token: response.data.token, playerId, roomCode: code, isHost: me.isHost, displayName: me.displayName })
          }
        }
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
    const stop = connectRoom(token, code, refresh)
    refresh()
    // Events invalidate snapshots. Serial fetching prevents older responses overriding newer ones.
    const offline = () => game.setState({ syncError: true })
    window.addEventListener('offline', offline)
    const interval = setInterval(refresh, 3800 + Math.random() * 600)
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
