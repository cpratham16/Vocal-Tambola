import { motion } from 'framer-motion'
import { clsx } from 'clsx'

const stateStyles = {
    idle: 'bg-white border-2 border-rule text-ink',
    selected: 'bg-yellow border-2 border-ink text-ink',
    locked: 'bg-yellow border-2 border-ink text-ink opacity-80',
    crossed: 'bg-paper border-2 border-rule text-ink-muted line-through',
    correct: 'bg-teal border-2 border-ink text-white',
    wrong: 'bg-coral border-2 border-ink text-white',
    missed: 'bg-paper border-2 border-rule text-ink-muted',
}

const spring = { type: 'spring', stiffness: 500, damping: 30 }

export default function GridCell({ word, state, onSelect, disabled }) {
    return (
        <motion.button
            type="button"
            disabled={disabled}
            aria-pressed={state === 'selected'}
            onClick={disabled ? undefined : onSelect}
            whileTap={disabled ? {} : { scale: 0.93, transition: spring }}
            animate={state === 'wrong' ? {
                x: [0, -6, 6, -4, 4, -2, 2, 0],
                transition: { duration: 0.35 }
            } : {}}
            className={clsx(
                'font-mono text-xs font-medium rounded-md min-h-[44px] px-1 py-2',
                'flex items-center justify-center text-center break-words',
                'transition-colors duration-200 cursor-pointer select-none',
                stateStyles[state] ?? stateStyles.idle,
                disabled && 'cursor-default',
            )}
        >
            {word}
        </motion.button>
    )
}
