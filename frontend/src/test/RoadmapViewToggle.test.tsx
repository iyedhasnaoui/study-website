import { fireEvent, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { beforeEach, expect, it } from 'vitest'

import { RoadmapViewToggle, useRoadmapViewMode, type RoadmapViewMode } from '../features/roadmap/olive/RoadmapViewToggle'

function Stored() {
  const [mode, setMode] = useRoadmapViewMode()
  return <RoadmapViewToggle mode={mode} onChange={setMode} />
}

beforeEach(() => window.localStorage.clear())

it('starts classic and remembers the reader choice', () => {
  const { unmount } = render(<Stored />)
  expect(screen.getByRole('radio', { name: 'Classic' })).toBeChecked()

  fireEvent.click(screen.getByRole('radio', { name: 'Olive tree' }))
  expect(screen.getByRole('radio', { name: 'Olive tree' })).toBeChecked()
  expect(window.localStorage.getItem('roadmap.viewMode')).toBe('olive')

  unmount()
  render(<Stored />)
  expect(screen.getByRole('radio', { name: 'Olive tree' })).toBeChecked()
})

it('moves with the arrow keys and keeps one tab stop', () => {
  function Local() {
    const [mode, setMode] = useState<RoadmapViewMode>('classic')
    return <RoadmapViewToggle mode={mode} onChange={setMode} />
  }
  render(<Local />)
  const classic = screen.getByRole('radio', { name: 'Classic' })
  const olive = screen.getByRole('radio', { name: 'Olive tree' })
  expect(classic).toHaveAttribute('tabindex', '0')
  expect(olive).toHaveAttribute('tabindex', '-1')

  fireEvent.keyDown(classic, { key: 'ArrowRight' })
  expect(olive).toBeChecked()
  expect(olive).toHaveFocus()

  fireEvent.keyDown(olive, { key: 'ArrowRight' })
  expect(classic).toBeChecked()
})
