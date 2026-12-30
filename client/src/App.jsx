import { lazy, Suspense } from 'react'
import { Routes, Route, Navigate } from 'react-router-dom'
import HomePage from './pages/HomePage'
const ProtectedRoute = lazy(() => import('./components/ProtectedRoute'))

const LobbyPage = lazy(() => import('./pages/LobbyPage'))
const GamePage = lazy(() => import('./pages/GamePage'))
const ResultsPage = lazy(() => import('./pages/ResultsPage'))

export default function App() {
  return <Suspense fallback={<p role="status">Loading…</p>}>
    <Routes>
      <Route path="/" element={<HomePage />} />
      <Route path="/room/:code" element={<ProtectedRoute />}>
        <Route path="lobby" element={<LobbyPage />} />
        <Route path="game" element={<GamePage />} />
        <Route path="results" element={<ResultsPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  </Suspense>
}
