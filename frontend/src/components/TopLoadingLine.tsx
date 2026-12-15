import { useEffect, useState } from 'react'

import { useIsLoading } from '../lib/loadingStore'

/** Show the line only after this delay, so fast requests do not flicker. */
const SHOW_DELAY_MS = 150

/** Thin indeterminate bar under the navbar while API requests are in flight. */
export function TopLoadingLine() {
  const busy = useIsLoading()
  const [visible, setVisible] = useState(false)

  useEffect(() => {
    if (!busy) {
      setVisible(false)
      return
    }
    const timer = window.setTimeout(() => setVisible(true), SHOW_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [busy])

  if (!visible) return null
  return (
    <div className="top-loading-line" role="progressbar" aria-label="Loading">
      <span className="top-loading-line__bar" />
    </div>
  )
}
