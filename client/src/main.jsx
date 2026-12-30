import { MotionConfig } from 'framer-motion'
import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { Toaster } from 'sonner'
import App from './App'
import '@fontsource-variable/syne'
import '@fontsource-variable/plus-jakarta-sans'
import '@fontsource/dm-mono/400.css'
import '@fontsource/dm-mono/500.css'
import './index.css'

ReactDOM.createRoot(document.getElementById('root')).render(
    <React.StrictMode>
        <BrowserRouter>
            <MotionConfig reducedMotion="user"><App /></MotionConfig>
            <Toaster
                position="top-center"
                toastOptions={{
                    classNames: {
                        toast: 'font-mono text-sm border-2 border-ink bg-paper text-ink rounded-md shadow-none',
                        success: '!bg-teal !text-ink !border-ink',
                        error: '!bg-coral !text-ink !border-ink',
                    },
                }}
            />
        </BrowserRouter>
    </React.StrictMode>,
)
