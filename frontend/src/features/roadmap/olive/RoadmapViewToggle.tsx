import { useCallback, useRef, useState, type KeyboardEvent } from 'react'

export type RoadmapViewMode = 'classic' | 'olive'

const STORAGE_KEY = 'roadmap.viewMode'
const OPTIONS: { value: RoadmapViewMode; label: string }[] = [
  { value: 'classic', label: 'Classic' },
  { value: 'olive', label: 'Olive tree' },
]

function readStoredMode(): RoadmapViewMode {
  try {
    return window.localStorage.getItem(STORAGE_KEY) === 'olive' ? 'olive' : 'classic'
  } catch {
    return 'classic'
  }
}

/** The reader's preferred roadmap view, remembered on this device. */
export function useRoadmapViewMode() {
  const [mode, setMode] = useState<RoadmapViewMode>(readStoredMode)
  const choose = useCallback((next: RoadmapViewMode) => {
    setMode(next)
    try {
      window.localStorage.setItem(STORAGE_KEY, next)
    } catch {
      // Private mode or full storage: the choice just isn't remembered.
    }
  }, [])
  return [mode, choose] as const
}

interface RoadmapViewToggleProps {
  mode: RoadmapViewMode
  onChange: (mode: RoadmapViewMode) => void
}

/** Two-option switch between the classic board and the olive tree; arrow keys move between them. */
export function RoadmapViewToggle({ mode, onChange }: RoadmapViewToggleProps) {
  const refs = useRef<(HTMLButtonElement | null)[]>([])

  const handleKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[event.key]
    if (!step) return
    event.preventDefault()
    const next = (index + step + OPTIONS.length) % OPTIONS.length
    onChange(OPTIONS[next].value)
    refs.current[next]?.focus()
  }

  return (
    <div role="radiogroup" aria-label="Roadmap view" className="roadmap-view-toggle">
      {OPTIONS.map((option, index) => {
        const checked = option.value === mode
        return (
          <button
            key={option.value}
            ref={(element) => { refs.current[index] = element }}
            type="button"
            role="radio"
            aria-checked={checked}
            tabIndex={checked ? 0 : -1}
            onClick={() => onChange(option.value)}
            onKeyDown={(event) => handleKeyDown(event, index)}
            className="roadmap-view-toggle__option"
          >
            {option.label}
          </button>
        )
      })}
    </div>
  )
}
