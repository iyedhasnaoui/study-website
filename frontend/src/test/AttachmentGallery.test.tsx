import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'

import { apiClient } from '../lib/apiClient'
import { AttachmentGallery } from '../features/forum/components/AttachmentGallery'
import { getAttachmentIdFromHash, getForumAttachmentHash, getForumRouteFromHash, getPostIdFromHash } from '../features/forum/forumRoutes'

vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ isReady: true, isAuthenticated: true }) }))
afterEach(() => vi.restoreAllMocks())

const base = { mimeType: 'x', sizeBytes: 2048, createdAt: null }
const pdf = { ...base, id: 5, filename: 'notes.pdf', type: 'PDF' as const }
const audio = { ...base, id: 6, filename: 'talk.mp3', type: 'AUDIO' as const }

it('opens PDFs in the viewer route of their post, without fetching anything', () => {
  const get = vi.spyOn(apiClient, 'get')
  render(<AttachmentGallery attachments={[pdf]} postId={12} />)

  expect(screen.getByRole('link', { name: /notes\.pdf/ })).toHaveAttribute('href', '#zitouna/forum/12/attachments/5')
  expect(get).not.toHaveBeenCalled()
})

it('plays audio from a signed link', async () => {
  const get = vi.spyOn(apiClient, 'get').mockResolvedValue({
    data: { url: 'http://files.test/files/forum/6?d=inline&exp=1&sig=a', downloadUrl: null, expiresAt: new Date(Date.now() + 600_000).toISOString() },
  })
  const { container } = render(<AttachmentGallery attachments={[audio]} postId={12} />)

  await waitFor(() => expect(container.querySelector('audio')).toHaveAttribute('src', 'http://files.test/files/forum/6?d=inline&exp=1&sig=a'))
  expect(get).toHaveBeenCalledWith('/api/forum/attachments/6/file-access')
})

it('tells anonymous visitors to sign in instead of playing media', async () => {
  vi.spyOn(apiClient, 'get').mockRejectedValue(Object.assign(new Error('401'), { isAxiosError: true, response: { status: 401 } }))
  const { container } = render(<AttachmentGallery attachments={[audio]} postId={12} />)

  expect(await screen.findByText('Sign in to view this file.')).toBeInTheDocument()
  expect(container.querySelector('audio')).toBeNull()
})

it('parses the attachment route without disturbing the post route', () => {
  const hash = getForumAttachmentHash(12, 5)
  expect(hash).toBe('#zitouna/forum/12/attachments/5')
  expect(getForumRouteFromHash(hash)).toBe('attachment')
  expect(getPostIdFromHash(hash)).toBe(12)
  expect(getAttachmentIdFromHash(hash)).toBe(5)
  expect(getForumRouteFromHash('#zitouna/forum/12')).toBe('post')
  expect(getForumRouteFromHash('#zitouna/forum/12/edit')).toBe('edit')
  expect(getPostIdFromHash('#zitouna/forum/12/edit')).toBe(12)
  expect(getAttachmentIdFromHash('#zitouna/forum/12')).toBeNull()
  expect(getForumRouteFromHash('#zitouna/forum/12/attachments/x')).toBeNull()
  expect(getForumRouteFromHash('#zitouna/forum')).toBeNull()
})

it('shows the author their edit: removed files hidden, new ones marked', () => {
  render(<AttachmentGallery postId={12} attachments={[
    { ...pdf, revisionState: 'PENDING_REMOVE' },
    { ...pdf, id: 7, filename: 'added.pdf', revisionState: 'PENDING_ADD' },
  ]} />)
  expect(screen.queryByText('notes.pdf')).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: /added\.pdf/ })).toHaveTextContent('Awaiting approval')
})
