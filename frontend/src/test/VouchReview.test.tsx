import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useAuth } from '../auth/AuthContext'
import { QueueRow } from '../features/zitouna/components/QueueRow'
import { ReviewDetailPage } from '../features/zitouna/components/ReviewDetailPage'
import type { ModerationQueueItem } from '../features/zitouna/types'

vi.mock('../auth/AuthContext', () => ({ useAuth: vi.fn() }))

const item: ModerationQueueItem = {
  area: 'VOUCH', id: 12, title: 'amine vouches for “Linear algebra”', authorId: 5, authorUsername: 'amine',
  status: 'PENDING', submittedAt: '2026-12-10T10:00:00',
  details: {
    version: 0, vouch: true, revisionSubmittedById: 5, roadmapId: 3, roadmapTitle: 'Master at TUM', roadmapAuthorId: 2,
    roadmapPublished: true, nodeId: 40, nodeTitle: 'Linear algebra', voucherUsername: 'amine', note: 'wrote the thread',
    addedBySelf: true, targetType: 'MATERIAL', targetId: 4, targetTitle: 'How I passed', tags: ['TUM'],
  },
}

const as = (id: number) => vi.mocked(useAuth).mockReturnValue({ session: { user: { id } } } as unknown as ReturnType<typeof useAuth>)

beforeEach(() => as(1))

describe('vouch review', () => {
  it('lists a vouch as its own queue entry', () => {
    render(<QueueRow item={item} />)
    const row = screen.getByRole('link')
    expect(row).toHaveAttribute('href', '#zitouna/admin/VOUCH/12')
    expect(row).toHaveTextContent('Vouch')
    expect(row).toHaveTextContent('amine vouches for “Linear algebra”')
  })

  it('shows the step, roadmap and post; only accept or reject, no edit', async () => {
    const onModerate = vi.fn().mockResolvedValue(undefined)
    render(<ReviewDetailPage item={item} loading={false} onBack={vi.fn()} onModerate={onModerate} onEdit={vi.fn()} />)

    expect(screen.getByText('Linear algebra')).toBeInTheDocument()
    expect(screen.getByText('Master at TUM')).toBeInTheDocument()
    expect(screen.getByText('The member themselves')).toBeInTheDocument()
    expect(screen.getByText('Linked learning material')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'How I passed' })).toHaveAttribute('href', '#zitouna/materials/4')
    expect(screen.getByRole('link', { name: /Open the step/ })).toHaveAttribute('href', '#zitouna/roadmaps/3/nodes/40')
    expect(screen.queryByRole('button', { name: 'Needs fixing' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Edit' })).toBeNull()

    fireEvent.change(screen.getByLabelText('Note to the member'), { target: { value: 'Not this step' } })
    fireEvent.click(screen.getByRole('button', { name: 'Reject' }))
    await waitFor(() => expect(onModerate).toHaveBeenCalledWith(item, 'reject', 'Not this step'))
  })

  it('does not let the roadmap author or the member decide', () => {
    as(2)
    const { unmount } = render(<ReviewDetailPage item={item} loading={false} onBack={vi.fn()} onModerate={vi.fn()} onEdit={vi.fn()} />)
    expect(screen.getByText(/This vouch is for your roadmap/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Accept' })).toBeNull()
    unmount()

    as(5)
    render(<ReviewDetailPage item={item} loading={false} onBack={vi.fn()} onModerate={vi.fn()} onEdit={vi.fn()} />)
    expect(screen.queryByRole('button', { name: 'Accept' })).toBeNull()
    expect(screen.getByRole('button', { name: 'Withdraw vouch' })).toBeInTheDocument()
  })
})
