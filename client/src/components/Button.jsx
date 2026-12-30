import { clsx } from 'clsx'

const variants = {
    primary: 'bg-coral text-ink border-2 border-ink hover:translate-y-[-2px]',
    ghost: 'bg-transparent text-ink border-2 border-ink hover:bg-ink hover:text-paper',
    ink: 'bg-ink-blue text-white border-2 border-ink-blue hover:translate-y-[-2px]',
    disabled: 'bg-neutral text-ink-muted border-2 border-rule cursor-not-allowed',
}

const sizes = {
    sm: 'h-8 px-3 text-sm',
    md: 'h-11 px-5 text-base',
    lg: 'h-14 px-8 text-lg w-full',
}

export default function Button({
    children,
    variant = 'primary',
    size = 'md',
    disabled = false,
    onClick,
    type = 'button',
    className,
    ...props
}) {
    const v = disabled ? 'disabled' : variant
    return (
        <button
            type={type}
            disabled={disabled}
            onClick={disabled ? undefined : onClick}
            className={clsx(
                'tap-button font-body font-semibold rounded-md transition-all duration-150 inline-flex items-center justify-center gap-2',
                variants[v],
                sizes[size],
                className
            )}
            {...props}
        >
            {children}
        </button>
    )
}
