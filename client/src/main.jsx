import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { Toaster } from 'sonner'
import App from './App'
import './index.css'

ReactDOM.createRoot(document.getElementById('root')).render(
    <React.StrictMode>
        <BrowserRouter>
            <App />
            <Toaster
                position="top-center"
                toastOptions={{
                    classNames: {
                        toast: 'font-mono text-sm border-2 border-ink bg-paper text-ink rounded-md shadow-none',
                        success: '!bg-teal !text-white !border-ink',
                        error: '!bg-coral !text-white !border-ink',
                    },
                }}
            />
        </BrowserRouter>
    </React.StrictMode>,
)
