import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { beforeEach, expect, it, vi } from 'vitest'

import { useAuth } from '../auth/AuthContext'
import { RoadmapDetailPage } from '../features/roadmap/RoadmapDetailPage'
import { deleteRoadmap, getRoadmapGraph } from '../features/roadmap/api/roadmapApi'
import type { RoadmapGraphResponseDto } from '../features/roadmap/types'

vi.mock('../auth/AuthContext', () => ({ useAuth: vi.fn() }))

vi.mock('../features/roadmap/api/roadmapApi', () => ({
  deleteRoadmap: vi.fn(),
  extractErrorMessage: (error: unknown) => error instanceof Error ? error.message : 'Unable to load roadmap.',
  getRoadmapGraph: vi.fn(),
}))

vi.mock('../features/roadmap/components/RoadmapGraphEditor', () => ({
  RoadmapGraphEditor: ({ topBar }: { topBar?: ReactNode }) => (
    <div data-testid="roadmap-graph-editor">{topBar}</div>
  ),
}))

vi.mock('../features/roadmap/components/RoadmapPreview', () => ({
  RoadmapPreview: () => <div data-testid="roadmap-preview" />,
}))

const graph: RoadmapGraphResponseDto = {
  roadmapId: 42,
  title: 'Linear Algebra Roadmap',
  description: 'A sample roadmap.',
  authorId: 7,
  authorUsername: 'student',
  createdAt: null,
  updatedAt: null,
  nodes: [],
  edges: [],
  advisories: [],
  tags: ['Algebra'],
}

const backToFeed = vi.fn()

beforeEach(() => {
  vi.mocked(useAuth).mockReturnValue({ session: null, isAdmin: false } as ReturnType<typeof useAuth>)
})

it('renders the roadmap after the loading state completes', async () => {
  let resolveGraph!: (value: RoadmapGraphResponseDto) => void
  vi.mocked(getRoadmapGraph).mockReturnValue(new Promise<RoadmapGraphResponseDto>((resolve) => {
    resolveGraph = resolve
  }))

  render(<RoadmapDetailPage roadmapId={42} onBackToFeed={backToFeed} />)

  expect(screen.getByText('Loading roadmap…')).toBeVisible()
  await act(async () => resolveGraph(graph))

  expect(screen.getByRole('heading', { name: graph.title })).toBeVisible()
  expect(screen.getByText('#Algebra')).toBeVisible()
  expect(screen.getByTestId('roadmap-preview')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
})

const signInAsAuthor = () =>
  vi.mocked(useAuth).mockReturnValue(
    { session: { user: { id: 7 } }, isAdmin: false } as ReturnType<typeof useAuth>,
  )

it('shows the author the preview with a way into the editor', async () => {
  signInAsAuthor()
  vi.mocked(getRoadmapGraph).mockResolvedValue(graph)

  render(<RoadmapDetailPage roadmapId={42} onBackToFeed={backToFeed} />)

  fireEvent.click(await screen.findByRole('button', { name: 'Edit' }))
  expect(window.location.hash).toBe('#zitouna/roadmaps/42/edit')
})

it('opens the editor on the edit route for the author', async () => {
  signInAsAuthor()
  vi.mocked(getRoadmapGraph).mockResolvedValue(graph)

  render(<RoadmapDetailPage roadmapId={42} isEditing onBackToFeed={backToFeed} />)

  expect(await screen.findByTestId('roadmap-graph-editor')).toBeVisible()
  // The editor offers both boards, like the preview.
  expect(screen.getByRole('radiogroup', { name: 'Roadmap view' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'View' }))
  expect(window.location.hash).toBe('#zitouna/roadmaps/42')
})

it('keeps the preview on the edit route for anyone who cannot edit', async () => {
  vi.mocked(getRoadmapGraph).mockResolvedValue(graph)

  render(<RoadmapDetailPage roadmapId={42} isEditing onBackToFeed={backToFeed} />)

  expect(await screen.findByTestId('roadmap-preview')).toBeVisible()
  expect(screen.queryByTestId('roadmap-graph-editor')).not.toBeInTheDocument()
})

it('shows a load error and lets the user return to the feed', async () => {
  vi.mocked(getRoadmapGraph).mockRejectedValue(new Error('Roadmap unavailable'))

  render(<RoadmapDetailPage roadmapId={42} onBackToFeed={backToFeed} />)

  expect(await screen.findByText('Roadmap unavailable')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '← Roadmaps' }))
  expect(backToFeed).toHaveBeenCalledOnce()
})

it('allows an admin to delete the roadmap after it loads', async () => {
  vi.mocked(useAuth).mockReturnValue({ session: null, isAdmin: true } as ReturnType<typeof useAuth>)
  vi.mocked(getRoadmapGraph).mockResolvedValue(graph)
  vi.mocked(deleteRoadmap).mockResolvedValue(undefined)
  vi.spyOn(window, 'confirm').mockReturnValue(true)

  render(<RoadmapDetailPage roadmapId={42} onBackToFeed={backToFeed} />)

  fireEvent.click(await screen.findByRole('button', { name: 'Delete roadmap' }))

  await waitFor(() => expect(deleteRoadmap).toHaveBeenCalledWith(42))
  expect(backToFeed).toHaveBeenCalledOnce()
})
it('tells an administrator that someone else\'s pending roadmap is pending review', async () => {
  vi.mocked(useAuth).mockReturnValue(
    { session: { user: { id: 1 } }, isAdmin: true } as ReturnType<typeof useAuth>,
  )
  vi.mocked(getRoadmapGraph).mockResolvedValue({ ...graph, moderationStatus: 'PENDING' })

  render(<RoadmapDetailPage roadmapId={42} onBackToFeed={backToFeed} />)

  expect(await screen.findByText(/Pending review\./)).toBeVisible()
  expect(screen.queryByText(/Awaiting admin approval/)).not.toBeInTheDocument()
})
