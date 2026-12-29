import { motion } from 'framer-motion'
import { clsx } from 'clsx'

export default function CountdownTimer({ remaining, total }) {
    const pct = total > 0 ? remaining / total : 0
    const isLow = remaining <= 5

    const barColor = pct > 0.5 ? 'bg-teal' : pct > 0.25 ? 'bg-yellow' : 'bg-coral'

    return (
        <div className="w-full">
            <div className="w-full h-2.5 bg-rule border-b-2 border-ink relative overflow-hidden rounded-none">
                <motion.div
                    className={clsx('h-full', barColor, isLow && 'animate-pulse')}
                    animate={{ width: `${pct * 100}%` }}
                    transition={{ ease: 'linear', duration: 1 }}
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
