import { act, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

import { TopLoadingLine } from '../components/TopLoadingLine'
import { beginRequest, endRequest } from '../lib/loadingStore'

beforeEach(() => { vi.useFakeTimers() })
afterEach(() => { vi.useRealTimers() })

it('appears only after a short delay and disappears when the last request settles', () => {
  render(<TopLoadingLine />)
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()

  act(() => { beginRequest(); beginRequest() })
  act(() => { vi.advanceTimersByTime(50) })
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
  act(() => { vi.advanceTimersByTime(150) })
  expect(screen.getByRole('progressbar', { name: 'Loading' })).toBeInTheDocument()

  act(() => { endRequest() })
  expect(screen.getByRole('progressbar')).toBeInTheDocument()
  act(() => { endRequest() })
  // Shown for 50ms so far: it stays until 400ms have passed, then fades for 200ms.
  act(() => { vi.advanceTimersByTime(300) })
  expect(screen.getByRole('progressbar')).toBeInTheDocument()
  act(() => { vi.advanceTimersByTime(60) })
  expect(screen.getByRole('progressbar')).toHaveClass('top-loading-line--leaving')
  act(() => { vi.advanceTimersByTime(200) })
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
})

it('returns to the full line when a new request starts while it fades out', () => {
  render(<TopLoadingLine />)
  act(() => { beginRequest() })
  act(() => { vi.advanceTimersByTime(150) })
  act(() => { endRequest() })
  act(() => { vi.advanceTimersByTime(400) })
  expect(screen.getByRole('progressbar')).toHaveClass('top-loading-line--leaving')
  act(() => { beginRequest() })
  expect(screen.getByRole('progressbar')).not.toHaveClass('top-loading-line--leaving')
  act(() => { endRequest() })
})

it('never shows for a request that finishes quickly', () => {
  render(<TopLoadingLine />)
  act(() => { beginRequest() })
  act(() => { vi.advanceTimersByTime(100) })
  act(() => { endRequest() })
  act(() => { vi.advanceTimersByTime(500) })
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
})
