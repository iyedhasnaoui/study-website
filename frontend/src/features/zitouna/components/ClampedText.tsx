import {useLayoutEffect, useRef, useState} from 'react'

/** Clamps text to three lines and offers "Show more" only when something is actually hidden. */
export function ClampedText({text}: {text: string}) {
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
    }, [text, expanded])

    return (
        <div className="min-w-0 overflow-hidden">
            <p ref={ref} className={`break-all ${expanded ? '' : 'line-clamp-3'}`} style={{maxWidth: '100%', wordBreak: 'break-word'}}>
                {text}
            </p>
            {overflows ? (
                <div className="mt-1 text-xs font-semibold">
                    <button type="button" className="text-amber-700 underline dark:text-amber-200"
                            aria-expanded={expanded} onClick={() => setExpanded((current) => !current)}>
                        {expanded ? 'Show less' : 'Show more'}
                    </button>
                </div>
            ) : null}
        </div>
    )
}
