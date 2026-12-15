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
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
})

it('never shows for a request that finishes quickly', () => {
  render(<TopLoadingLine />)
  act(() => { beginRequest() })
  act(() => { vi.advanceTimersByTime(100) })
  act(() => { endRequest() })
  act(() => { vi.advanceTimersByTime(500) })
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()
})
