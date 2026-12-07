import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import { apiClient } from '../lib/apiClient'
import AttachmentViewerPage from '../features/forum/AttachmentViewerPage'

const api = vi.hoisted(() => ({ getForumPostById: vi.fn(), getRepliesByPostId: vi.fn() }))
vi.mock('../features/forum/api/forumApi', () => api)
const viewer = vi.hoisted(() => ({ file: null as unknown }))
vi.mock('react-pdf', () => ({
  pdfjs: { GlobalWorkerOptions: {} },
  Document: (props: { file: unknown }) => { viewer.file = props.file; return <div data-testid="pdf-document" /> },
  Page: () => null,
}))

vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ isReady: true, isAuthenticated: true }) }))
afterEach(() => vi.restoreAllMocks())

const attachment = { id: 5, filename: 'notes.pdf', mimeType: 'application/pdf', type: 'PDF', sizeBytes: 2048, createdAt: null }
const post = { id: 12, title: 'A question', authorUsername: 'sam', attachments: [], tags: [], content: '', replyCount: 1 }
const link = { data: { url: 'http://files.test/f/5?d=inline', downloadUrl: 'http://files.test/f/5?d=attachment', expiresAt: new Date(Date.now() + 600_000).toISOString() } }

it('shows a post attachment in the shared viewer with its details', async () => {
  api.getForumPostById.mockResolvedValue({ ...post, attachments: [attachment] })
  const get = vi.spyOn(apiClient, 'get').mockResolvedValue(link)
  render(<AttachmentViewerPage postId={12} attachmentId={5} onBack={vi.fn()} />)

  await screen.findByTestId('pdf-document')
  expect(get).toHaveBeenCalledWith('/api/forum/attachments/5/file-access')
  expect(viewer.file).toBe('http://files.test/f/5?d=inline')
  expect(screen.getByText('A question')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Download' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '← Back to post' })).toBeInTheDocument()
  expect(api.getRepliesByPostId).not.toHaveBeenCalled()
})

it('finds an attachment that belongs to a reply', async () => {
  api.getForumPostById.mockResolvedValue(post)
  api.getRepliesByPostId.mockResolvedValue([{ id: 1, postId: 12, attachments: [attachment] }])
  vi.spyOn(apiClient, 'get').mockResolvedValue(link)
  render(<AttachmentViewerPage postId={12} attachmentId={5} onBack={vi.fn()} />)

  await screen.findByTestId('pdf-document')
})

it('reports an unknown attachment', async () => {
  api.getForumPostById.mockResolvedValue(post)
  api.getRepliesByPostId.mockResolvedValue([])
  const get = vi.spyOn(apiClient, 'get')
  render(<AttachmentViewerPage postId={12} attachmentId={99} onBack={vi.fn()} />)

  expect(await screen.findByText('This attachment could not be found.')).toBeInTheDocument()
  await waitFor(() => expect(get).not.toHaveBeenCalled())
})
