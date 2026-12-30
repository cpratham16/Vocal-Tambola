import { clsx } from 'clsx'

export default function CountdownTimer({ remaining, total }) {
    const pct = total > 0 ? remaining / total : 0
    const isLow = remaining <= 5

    const barColor = pct > 0.5 ? 'bg-teal' : pct > 0.25 ? 'bg-yellow' : 'bg-coral'

    return (
        <div className="w-full">
            <div className="w-full h-2.5 bg-rule border-b-2 border-ink relative overflow-hidden rounded-none">
                <div
                    className={clsx('h-full origin-left transition-transform duration-1000 ease-linear', barColor, isLow && 'animate-pulse')}
                    style={{ transform: `scaleX(${pct})` }}
                />
            </div>
            <p className={clsx(
                'font-mono text-xs mt-1 text-right tabular-nums',
                isLow ? 'text-red-800 font-medium' : 'text-ink-muted'
            )}>
                {remaining}s
            </p>
        </div>
    )
}
