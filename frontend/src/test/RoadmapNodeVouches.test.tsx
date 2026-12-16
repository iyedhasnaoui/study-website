import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useAuth } from '../auth/AuthContext'
import { addRoadmapVouch, getVouchSubmissions, removeRoadmapVouch } from '../features/roadmap/api/roadmapApi'
import { RoadmapNodeVouches } from '../features/roadmap/components/RoadmapNodeVouches'
import type { RoadmapNodeVouch } from '../features/roadmap/types'

vi.mock('../auth/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../features/roadmap/api/roadmapApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../features/roadmap/api/roadmapApi')>()),
  addRoadmapVouch: vi.fn(),
  removeRoadmapVouch: vi.fn(),
  getVouchSubmissions: vi.fn(),
}))

const signedIn = (id: number | null, canContribute = true, isAdmin = false) =>
  ({ session: id == null ? null : { user: { id } }, canContribute, isAdmin }) as unknown as ReturnType<typeof useAuth>

const vouch = (patch: Partial<RoadmapNodeVouch> = {}): RoadmapNodeVouch => ({
  id: 1, voucherId: 5, voucherUsername: 'amine', note: 'wrote the forum thread (2025)', targetType: 'FORUM', targetId: 4,
  targetTitle: 'How I passed', status: 'APPROVED', decisionNote: null, canRemove: false, ...patch,
})

beforeEach(() => {
  vi.mocked(useAuth).mockReturnValue(signedIn(null))
  vi.mocked(getVouchSubmissions).mockResolvedValue([])
})

describe('RoadmapNodeVouches', () => {
  it('shows accepted people to readers as "Confirmed by", with their forum post', () => {
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[vouch()]} />)
    const section = screen.getByRole('region', { name: 'Confirmed by' })
    expect(within(section).getByText('amine')).toBeInTheDocument()
    expect(within(section).getByText(/wrote the forum thread/)).toBeInTheDocument()
    expect(within(section).getByRole('link', { name: 'Forum post: How I passed' })).toHaveAttribute('href', '#zitouna/forum/4')
    // Signed out: nothing to add, nothing to remove.
    expect(within(section).queryByRole('button')).toBeNull()
  })

  it('links learning materials and roadmaps too, and hides a removed submission', () => {
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[
      vouch({ id: 1, targetType: 'MATERIAL', targetId: 9, targetTitle: 'Exam notes' }),
      vouch({ id: 2, voucherUsername: 'sara', targetType: 'ROADMAP', targetId: 12, targetTitle: 'Master at TUM' }),
      vouch({ id: 3, voucherUsername: 'karl', targetType: null, targetId: null, targetTitle: null }),
    ]} />)
    expect(screen.getByRole('link', { name: 'Learning material: Exam notes' })).toHaveAttribute('href', '#zitouna/materials/9')
    expect(screen.getByRole('link', { name: 'Roadmap: Master at TUM' })).toHaveAttribute('href', expect.stringMatching(/roadmaps\/12$/))
    expect(screen.getAllByRole('link')).toHaveLength(2)
  })

  it('renders nothing for readers when nobody vouched', () => {
    const { container } = render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[]} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('lets a contributor vouch for themselves with one of their submissions', async () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(9))
    vi.mocked(getVouchSubmissions).mockResolvedValue([
      { targetType: 'FORUM', targetId: 77, title: 'My thread' },
      { targetType: 'MATERIAL', targetId: 77, title: 'My notes' },
      { targetType: 'ROADMAP', targetId: 5, title: 'My roadmap' },
    ])
    vi.mocked(addRoadmapVouch).mockResolvedValue(vouch({
      id: 2, voucherId: 9, voucherUsername: 'me', note: 'did it', targetType: 'MATERIAL', targetId: 77, targetTitle: 'My notes',
      status: 'PENDING', canRemove: true,
    }))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[]} />)

    fireEvent.click(screen.getByRole('button', { name: '+ I did this step' }))
    await waitFor(() => expect(getVouchSubmissions).toHaveBeenCalledWith(3, undefined))
    const picker = await screen.findByRole('combobox', { name: /Their submission/ })
    await waitFor(() => expect(picker).toBeEnabled())
    // Grouped by kind; the same id in two kinds stays two different choices.
    expect(within(picker).getByRole('group', { name: 'Forum posts' })).toBeInTheDocument()
    expect(within(picker).getByRole('group', { name: 'Learning materials' })).toBeInTheDocument()
    expect(within(picker).getByRole('group', { name: 'Roadmaps' })).toBeInTheDocument()
    fireEvent.change(picker, { target: { value: 'MATERIAL:77' } })
    fireEvent.change(screen.getByRole('textbox', { name: /Note/ }), { target: { value: ' did it ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Send for approval' }))

    await screen.findByText(/Sent for approval/)
    expect(addRoadmapVouch).toHaveBeenCalledWith(3, 10, { username: undefined, note: 'did it', targetType: 'MATERIAL', targetId: 77 })
    expect(screen.getByText('Awaiting approval')).toBeInTheDocument()
    // One vouch per member and step.
    expect(screen.queryByRole('button', { name: '+ I did this step' })).toBeNull()
  })

  it('refuses notes over 200 characters', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(9))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[]} />)
    fireEvent.click(screen.getByRole('button', { name: '+ I did this step' }))
    fireEvent.change(screen.getByRole('textbox', { name: /Note/ }), { target: { value: 'x'.repeat(201) } })
    expect(screen.getByRole('button', { name: 'Send for approval' })).toBeDisabled()
    expect(screen.getByText(/Too long/)).toBeInTheDocument()
  })

  it('lets the author add another member by username and remove a vouch', async () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(1))
    vi.mocked(addRoadmapVouch).mockResolvedValue(vouch({ id: 3, voucherId: 6, voucherUsername: 'sara', note: null, targetType: null, targetId: null, targetTitle: null, status: 'PENDING', canRemove: true }))
    vi.mocked(removeRoadmapVouch).mockResolvedValue()
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[vouch({ status: 'PENDING', canRemove: true })]} canAddOthers />)

    const section = screen.getByRole('region', { name: 'Vouched by' })
    expect(within(section).getByText('Awaiting approval')).toBeInTheDocument()
    fireEvent.click(within(section).getByRole('button', { name: '+ add a person' }))
    const username = screen.getByRole('textbox', { name: /username/ })
    fireEvent.change(username, { target: { value: 'sara' } })
    fireEvent.blur(username)
    await waitFor(() => expect(getVouchSubmissions).toHaveBeenCalledWith(3, 'sara'))
    fireEvent.click(screen.getByRole('button', { name: 'Send for approval' }))
    await screen.findByText('sara')
    expect(addRoadmapVouch).toHaveBeenCalledWith(3, 10, { username: 'sara', note: undefined, targetType: null, targetId: null })

    fireEvent.click(screen.getByRole('button', { name: 'Remove vouch by amine' }))
    await waitFor(() => expect(screen.queryByText('amine')).toBeNull())
    expect(removeRoadmapVouch).toHaveBeenCalledWith(3, 1)
  })

  it('gives the author no controls in the read view: they edit "Vouched by" in edit mode', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(1))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} roadmapAuthorId={1}
                               vouches={[vouch({ status: 'PENDING', canRemove: true })]} />)
    expect(screen.getByRole('region', { name: 'Confirmed by' })).toBeInTheDocument()
    expect(screen.queryByRole('button')).toBeNull()
  })

  it('gives admins no controls in the read view: they review vouches in the queue', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(8, true, true))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} roadmapAuthorId={1}
                               vouches={[vouch({ canRemove: true })]} />)
    expect(screen.queryByRole('button')).toBeNull()
  })

  it('keeps self-vouching and removing your own vouch in the read view for other members', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(5))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} roadmapAuthorId={1}
                               vouches={[vouch({ status: 'PENDING', canRemove: true })]} />)
    expect(screen.getByRole('button', { name: 'Remove vouch by amine' })).toBeInTheDocument()
  })

  it('explains why people cannot be added to an unsaved or not yet approved step', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(1))
    const { rerender } = render(<RoadmapNodeVouches roadmapId={3} nodeId={null} canAddOthers />)
    expect(screen.getByText('Save the graph to add people to this step.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ add a person' })).toBeNull()
    rerender(<RoadmapNodeVouches roadmapId={3} nodeId={-2} canAddOthers />)
    expect(screen.getByText(/new in your edit under review/)).toBeInTheDocument()
  })

  it('shows a rejected vouch with the note to its member, who may send it again', () => {
    vi.mocked(useAuth).mockReturnValue(signedIn(5))
    render(<RoadmapNodeVouches roadmapId={3} nodeId={10} vouches={[vouch({ status: 'REJECTED', decisionNote: 'Wrong step', canRemove: true })]} />)
    expect(screen.getByText('Not accepted: Wrong step')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '+ I did this step' })).toBeInTheDocument()
  })
})
