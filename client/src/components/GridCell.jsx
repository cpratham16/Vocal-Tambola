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

export default function GridCell({ word, state, onSelect, disabled }) {
    return (
        <button
            type="button"
            disabled={disabled}
            aria-pressed={state === 'selected'}
            onClick={disabled ? undefined : onSelect}
            className={clsx(
                'tap-cell font-mono text-xs font-medium rounded-md min-h-[44px] px-1 py-2',
                'flex items-center justify-center text-center break-words',
                'transition-colors duration-200 cursor-pointer select-none',
                stateStyles[state] ?? stateStyles.idle,
                disabled && 'cursor-default',
            )}
        >
            {word}
        </button>
    )
}
