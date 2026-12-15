import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'
import { ModerationStatusNotice } from '../components/ModerationStatusNotice'

const notice = (text: RegExp) => screen.getByText(text).closest('.zitouna-notice')

it('shows the admin note on a needs-fixing notice in the needs-fixing colour', () => {
  render(<ModerationStatusNotice subject="post" status="NEEDS_FIXING" note="Add the course year" />)
  expect(notice(/Add the course year/)).toHaveClass('zitouna-notice--fixing')
})

it('uses the pending colour while awaiting approval and says readers keep the approved version for edits', () => {
  render(<ModerationStatusNotice subject="material" status="PENDING" revision />)
  expect(notice(/Awaiting admin approval/)).toHaveClass('zitouna-notice--pending')
  expect(screen.getByText(/Readers see the approved version/)).toBeVisible()
})

it('shows the note of an accepted submission in the green notice, and nothing without a note', () => {
  const { rerender } = render(<ModerationStatusNotice subject="roadmap" status="APPROVED" approvalNote="Great work" />)
  expect(notice(/Great work/)).toHaveClass('zitouna-notice--done')
  rerender(<ModerationStatusNotice subject="roadmap" status="APPROVED" />)
  expect(document.querySelector('.zitouna-notice')).toBeNull()
})

it('shows a rejected edit with its note', () => {
  render(<ModerationStatusNotice subject="post" status="APPROVED" editRejectedAt="2026-12-01T10:00:00" editRejectionNote="Too vague" />)
  expect(notice(/Too vague/)).toHaveClass('zitouna-notice--rejected')
})

it('shows only the latest notice and lets the reader close it', () => {
  render(<ModerationStatusNotice subject="material" status="APPROVED" approvalNote="Old praise"
                                 editRejectedAt="2026-12-01T10:00:00" editRejectionNote="Too vague"
                                 deletionRejectedAt="2026-12-05T10:00:00" deletionRejectionNote="Still useful" />)
  expect(document.querySelectorAll('.zitouna-notice')).toHaveLength(1)
  expect(screen.getByText(/Still useful/)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: 'Dismiss' }))
  expect(document.querySelector('.zitouna-notice')).toBeNull()
})

it('puts the status before older notes', () => {
  render(<ModerationStatusNotice subject="post" status="PENDING" revision editRejectedAt="2026-12-01T10:00:00" />)
  expect(document.querySelectorAll('.zitouna-notice')).toHaveLength(1)
  expect(screen.getByText(/Awaiting admin approval/)).toBeVisible()
})

it('stays closed after the page is opened again, until there is a new note', () => {
  window.localStorage.clear()
  const props = { subject: 'material', status: 'NEEDS_FIXING' as const, dismissKey: 'material:7', version: 'v1' }
  const first = render(<ModerationStatusNotice {...props} note="Add the year" />)
  fireEvent.click(screen.getByRole('button', { name: 'Dismiss' }))
  first.unmount()

  const again = render(<ModerationStatusNotice {...props} note="Add the year" />)
  expect(document.querySelector('.zitouna-notice')).toBeNull()
  again.unmount()

  render(<ModerationStatusNotice {...props} note="Add the year and the course" />)
  expect(screen.getByText(/and the course/)).toBeVisible()
})
