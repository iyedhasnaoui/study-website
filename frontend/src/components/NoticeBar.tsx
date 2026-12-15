import type {ReactNode} from 'react'

/** The colour follows the status tags: green = accepted / done, amber = awaiting approval, orange = needs fixing. */
export type NoticeTone = 'done' | 'gold' | 'pending' | 'fixing' | 'rejected' | 'neutral'

/**
 * The page-level notice bar under the Zitouna tabs ("Your learning material is in the admin approval queue", admin
 * notes, ...). Every notice uses it, so they all look and sit the same. Pass {@code onDismiss} for one-off messages;
 * status notices stay as long as the status does.
 */
export function NoticeBar({tone = 'done', onDismiss, shell = false, children}: {
    tone?: NoticeTone
    onDismiss?: () => void
    /** Add the page width wrapper when the bar is not already inside one. */
    shell?: boolean
    children: ReactNode
}) {
    return (
        <div className={`zitouna-notice zitouna-notice--${tone}${shell ? ' section-shell' : ''} flex items-center justify-between`}
             role="status">
            <span className="min-w-0 break-words">{children}</span>
            {onDismiss ? (
                <button type="button" className="ml-4 font-bold opacity-70 hover:opacity-100" aria-label="Dismiss"
                        onClick={onDismiss}>
                    ✕
                </button>
            ) : null}
        </div>
    )
}
