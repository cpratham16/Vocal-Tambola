import { Routes, Route, Navigate } from 'react-router-dom'
import HomePage from './pages/HomePage'
import LobbyPage from './pages/LobbyPage'
import GamePage from './pages/GamePage'
import ResultsPage from './pages/ResultsPage'
import ProtectedRoute from './components/ProtectedRoute'

export default function App() {
    return (
        <Routes>
            <Route path="/" element={<HomePage />} />
            <Route
                path="/room/:code/lobby"
                element={<ProtectedRoute><LobbyPage /></ProtectedRoute>}
            />
            <Route
                path="/room/:code/game"
                element={<ProtectedRoute><GamePage /></ProtectedRoute>}
            />
            <Route
                path="/room/:code/results"
                element={<ProtectedRoute><ResultsPage /></ProtectedRoute>}
            />
            <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
    )
}
