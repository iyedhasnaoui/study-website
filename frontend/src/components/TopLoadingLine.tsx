import { useEffect, useRef, useState } from 'react'

import { useIsLoading } from '../lib/loadingStore'

/** Show the line only after this delay, so fast requests do not flicker. */
const SHOW_DELAY_MS = 150
/** Once shown, keep the line at least this long, so a short request does not blink. */
const MIN_VISIBLE_MS = 400
/** Fade-out duration; keep in sync with `.top-loading-line` in App.css. */
const FADE_MS = 200

type Phase = 'hidden' | 'visible' | 'leaving'

/** Thin indeterminate bar under the navbar while API requests are in flight. */
export function TopLoadingLine() {
  const busy = useIsLoading()
  const [phase, setPhase] = useState<Phase>('hidden')
  const shownAt = useRef(0)

  useEffect(() => {
    if (busy) {
      if (phase !== 'hidden') {
        if (phase === 'leaving') setPhase('visible')
        return
      }
      const timer = window.setTimeout(() => {
        shownAt.current = Date.now()
        setPhase('visible')
      }, SHOW_DELAY_MS)
      return () => window.clearTimeout(timer)
    }
    if (phase === 'visible') {
      const wait = Math.max(0, MIN_VISIBLE_MS - (Date.now() - shownAt.current))
      const timer = window.setTimeout(() => setPhase('leaving'), wait)
      return () => window.clearTimeout(timer)
    }
    if (phase === 'leaving') {
      const timer = window.setTimeout(() => setPhase('hidden'), FADE_MS)
      return () => window.clearTimeout(timer)
    }
  }, [busy, phase])

  if (phase === 'hidden') return null
  return (
    <div
      className={`top-loading-line${phase === 'leaving' ? ' top-loading-line--leaving' : ''}`}
      role="progressbar"
      aria-label="Loading"
    >
      <span className="top-loading-line__bar" />
    </div>
  )
}
