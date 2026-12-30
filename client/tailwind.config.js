/** @type {import('tailwindcss').Config} */
export default {
    content: ['./index.html', './src/**/*.{js,jsx}'],
    theme: {
        extend: {
            colors: {
                paper: '#F5F0E8',
                ink: '#1A1A1A',
                'ink-muted': '#5C5C5C',
                'ink-blue': '#1B2A4A',
                coral: '#FF4B26',
                yellow: '#FFD93D',
                teal: '#0BBFB2',
                rule: '#D4CFC6',
                neutral: '#E8E3DA',
            },
            fontFamily: {
                display: ['Syne Variable', 'sans-serif'],
                body: ['Plus Jakarta Sans Variable', 'sans-serif'],
                mono: ['DM Mono', 'monospace'],
            },
            borderWidth: { '3': '3px' },
            letterSpacing: {
                widest: '0.15em',
            },
        },
    },
    plugins: [],
}
