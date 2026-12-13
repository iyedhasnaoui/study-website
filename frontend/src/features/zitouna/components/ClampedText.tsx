import {type ReactNode, useLayoutEffect, useRef, useState} from 'react'

import '../../roadmap/roadmap.css'

// Spelled out so Tailwind can find the class names.
const CLAMP_CLASSES = {1: 'line-clamp-1', 2: 'line-clamp-2', 3: 'line-clamp-3'}

/**
 * Clamps text to a few lines and offers "Show more" only when something is actually hidden.
 * `extra` is only rendered once expanded, so it counts as hidden.
 */
export function ClampedText({text, lines = 3, extra}: {text: string, lines?: 1 | 2 | 3, extra?: ReactNode}) {
    const ref = useRef<HTMLParagraphElement>(null)
    const [expanded, setExpanded] = useState(false)
    const [overflows, setOverflows] = useState(false)

    useLayoutEffect(() => {
        const element = ref.current
        if (!element || expanded) return
        const measure = () => setOverflows(element.scrollHeight > element.clientHeight)
        measure()
        if (typeof ResizeObserver === 'undefined') return
        const observer = new ResizeObserver(measure)
        observer.observe(element)
        return () => observer.disconnect()
    }, [text, expanded, lines])

    return (
        <div className="min-w-0 overflow-hidden">
            <p ref={ref} className={`break-all ${expanded ? '' : CLAMP_CLASSES[lines]}`} style={{maxWidth: '100%', wordBreak: 'break-word'}}>
                {text}
            </p>
            {expanded ? extra : null}
            {overflows || extra ? (
                <div className="mt-1">
                    <button type="button" className="roadmap-link"
                            aria-expanded={expanded} onClick={() => setExpanded((current) => !current)}>
                        {expanded ? 'Show less' : 'Show more'}
                    </button>
                </div>
            ) : null}
        </div>
    )
}
