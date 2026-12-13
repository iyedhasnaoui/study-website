import { useEffect, useLayoutEffect, useRef, type ReactNode } from 'react'

import '../roadmap.css'

interface RoadmapOverlayPanelProps {
  label: string
  onClose: () => void
  children: ReactNode
}

/**
 * Panel laid over a board: right side, or a bottom sheet on narrow screens. Give it a `key` per
 * node so focus follows the selection.
 */
export function RoadmapOverlayPanel({ label, onClose, children }: RoadmapOverlayPanelProps) {
  const panelRef = useRef<HTMLElement>(null)

  // A layout effect, so its cleanup still sees where focus is before the panel leaves the page.
  useLayoutEffect(() => {
    const panel = panelRef.current
    const opener = document.activeElement as HTMLElement | null
    panel?.focus({ preventScroll: true })
    return () => {
      if (panel?.contains(document.activeElement)) opener?.focus({ preventScroll: true })
    }
  }, [])

  useEffect(() => {
    const dismissOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', dismissOnEscape)
    return () => document.removeEventListener('keydown', dismissOnEscape)
  }, [onClose])

  return (
    <aside
      ref={panelRef}
      role="dialog"
      aria-label={`${label} details`}
      tabIndex={-1}
      className="roadmap-card roadmap-overlay"
    >
      <div className="flex items-center justify-between gap-4 px-6 pt-4 pb-2">
        <p className="eyebrow">{label}</p>
        <button type="button" onClick={onClose} aria-label="Close" className="roadmap-close -mr-2">
          <span aria-hidden="true">×</span>
        </button>
      </div>
      <div className="roadmap-overlay__body min-h-0 flex-1 overflow-y-auto px-6 pb-6">{children}</div>
    </aside>
  )
}
