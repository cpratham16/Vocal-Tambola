import { motion, AnimatePresence } from 'framer-motion'

const gentleSpring = { type: 'spring', stiffness: 200, damping: 25 }

export default function QuestionBanner({ clueType, clueWord, round, total }) {
    return (
        <AnimatePresence mode="wait">
            <motion.div
                key={round}
                initial={{ opacity: 0, scale: 0.96, y: 20 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 1.04 }}
                transition={gentleSpring}
                className="bg-ink-blue border-3 border-ink rounded-lg p-5 text-center w-full"
            >
                <div className="flex items-center justify-between mb-3">
                    <span className="font-mono text-sm text-paper/60">
                        Q {String(round).padStart(2, '0')}/{total}
                    </span>
                    <span className={`font-mono text-xs font-medium px-2 py-1 rounded border-2 border-ink uppercase tracking-widest
            ${clueType === 'SYNONYM' ? 'bg-teal text-white' : 'bg-yellow text-ink'}`}>
                        {clueType}
                    </span>
                </div>
                <p className="font-body text-sm text-paper/60 mb-2">
                    Find the {clueType?.toLowerCase()} of
                </p>
                <h2 className="font-display font-extrabold text-4xl text-paper tracking-tight leading-none">
                    {clueWord}
                </h2>
            </motion.div>
        </AnimatePresence>
    )
}
