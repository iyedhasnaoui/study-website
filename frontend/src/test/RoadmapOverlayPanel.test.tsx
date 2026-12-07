import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'

import { RoadmapOverlayPanel } from '../features/roadmap/components/RoadmapOverlayPanel'

it('takes focus and closes with the button or Escape', () => {
  const close = vi.fn()
  render(<RoadmapOverlayPanel label="Core step" onClose={close}>Notes</RoadmapOverlayPanel>)

  expect(screen.getByRole('dialog', { name: 'Core step details' })).toHaveFocus()
  fireEvent.click(screen.getByRole('button', { name: 'Close' }))
  fireEvent.keyDown(document, { key: 'Escape' })

  expect(close).toHaveBeenCalledTimes(2)
})

it('returns focus to what opened it', () => {
  const opener = document.body.appendChild(document.createElement('button'))
  opener.focus()
  const { unmount } = render(
    <RoadmapOverlayPanel label="Core step" onClose={vi.fn()}>Notes</RoadmapOverlayPanel>,
  )

  unmount()

  expect(opener).toHaveFocus()
  opener.remove()
})
