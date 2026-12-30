export default function QuestionBanner({ clueType, clueWord, round, total }) {
    return (
        <div key={round} className="enter-clue bg-ink-blue border-3 border-ink rounded-lg p-5 text-center w-full">
            <div className="flex items-center justify-between mb-3">
                <span className="font-mono text-sm text-paper">
                    Q {String(round).padStart(2, '0')}/{total}
                </span>
                <span className={`font-mono text-xs font-medium px-2 py-1 rounded border-2 border-ink uppercase tracking-widest
            ${clueType === 'SYNONYM' ? 'bg-teal text-ink' : 'bg-yellow text-ink'}`}>
                    {clueType}
                </span>
            </div>
            <p className="font-body text-sm text-paper mb-2">
                Find the {clueType?.toLowerCase()} of
            </p>
            <h2 className="font-display font-extrabold text-2xl sm:text-4xl text-paper tracking-tight leading-none">
                {clueWord}
            </h2>
        </div>
    )
}
