import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'
import { PostCard } from '../features/forum/components/PostCard'
import type { ForumPostResponseDto } from '../features/forum/types'

const auth = vi.hoisted(() => ({ session: null as null | { user: { id: number } }, role: null as null | 'VIEWER' | 'CONTRIBUTOR' | 'ADMIN' }))
vi.mock('../auth/AuthContext', () => ({ useAuth: () => auth }))

const post: ForumPostResponseDto = { id: 7, title: 'Local discussion', content: 'Original content', authorId: 1,
  authorUsername: 'author', tags: [], moderationStatus: 'APPROVED', moderationNote: null,
  attachments: [], createdAt: null, updatedAt: null, editedAt: null, replyCount: 2 }
const onDelete = vi.fn()
beforeEach(() => { auth.session = null; auth.role = null })

it.each([[0, '0 replies'], [1, '1 reply'], [2, '2 replies']] as const)('displays %s replies', (replyCount, label) => {
  render(<PostCard post={{ ...post, replyCount }} onOpenPost={vi.fn()} />)
  expect(screen.getByText(label, { exact: false })).toBeInTheDocument()
})

const pdf = { id: 5, filename: 'notes.pdf', mimeType: 'application/pdf', type: 'PDF' as const, sizeBytes: 2048, createdAt: null }

it('shows the attachment count in the feed metadata only when a post has attachments', () => {
  const { rerender } = render(<PostCard post={post} onOpenPost={vi.fn()} />)
  expect(screen.queryByRole('img', { name: /attachment/ })).not.toBeInTheDocument()

  rerender(<PostCard post={{ ...post, attachments: [pdf, { ...pdf, id: 6 }] }} onOpenPost={vi.fn()} />)
  expect(screen.getByRole('img', { name: '2 attachments' })).toBeInTheDocument()
})

it.each(['anonymous', 'other viewer', 'other contributor'])('hides edit/delete for %s', (kind) => {
  if (kind !== 'anonymous') auth.session = { user: { id: 2 } }
  auth.role = kind === 'other contributor' ? 'CONTRIBUTOR' : kind === 'other viewer' ? 'VIEWER' : null
  render(<PostCard post={post} onDelete={onDelete} />)
  expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument()
})

it.each(['own contributor', 'other admin'])('allows edit/delete for %s', async (kind) => {
  auth.session = { user: { id: kind === 'own contributor' ? 1 : 2 } }
  auth.role = kind === 'other admin' ? 'ADMIN' : 'CONTRIBUTOR'
  const onEditPost = vi.fn()
  render(<PostCard post={post} onDelete={onDelete} onEditPost={onEditPost} />)
  await userEvent.click(screen.getByRole('button', { name: 'Edit' }))
  expect(onEditPost).toHaveBeenCalledWith(7)
  await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
  expect(onDelete).toHaveBeenCalledWith(7)
})

it('hides Edit on a rejected post', () => {
  auth.session = { user: { id: 1 } }; auth.role = 'CONTRIBUTOR'
  render(<PostCard post={{ ...post, moderationStatus: 'REJECTED' }} onEditPost={vi.fn()} />)
  expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
})

it('lets a viewer edit their own post while keeping Delete unavailable', () => {
  auth.session = { user: { id: 1 } }
  auth.role = 'VIEWER'
  render(<PostCard post={post} onDelete={onDelete} onEditPost={vi.fn()} />)
  expect(screen.getByRole('button', { name: 'Edit' })).toBeEnabled()
  expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument()
})

it('shows the username without an ID and hides a same-day edit', () => {
  render(<PostCard post={{ ...post, createdAt: '2020-11-02T09:00:00', editedAt: '2020-11-02T17:00:00' }} />)
  expect(screen.getByText('author')).toBeInTheDocument()
  expect(screen.queryByText(/#1/)).not.toBeInTheDocument()
  expect(screen.queryByText(/edited/)).not.toBeInTheDocument()
})

it('shows the edit date when it falls on another day', () => {
  render(<PostCard post={{ ...post, createdAt: '2020-11-02T09:00:00', editedAt: '2020-11-06T09:00:00' }} />)
  expect(screen.getByText(/^edited /)).toBeInTheDocument()
})

it('shows no edit date when only the record changed', () => {
  render(<PostCard post={{ ...post, createdAt: '2020-11-02T09:00:00', updatedAt: '2020-11-06T09:00:00' }} />)
  expect(screen.queryByText(/edited/)).not.toBeInTheDocument()
})
