import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'
import { EditPostPage } from '../features/forum/EditPostPage'
import { addPostAttachments, getForumPostById, keepPostAttachment, removePostAttachment, updatePost } from '../features/forum/api/forumApi'
import type { ForumPostResponseDto } from '../features/forum/types'

const auth = vi.hoisted(() => ({ session: null as null | { user: { id: number } }, role: null as null | 'VIEWER' | 'CONTRIBUTOR' | 'ADMIN' }))
vi.mock('../auth/AuthContext', () => ({ useAuth: () => auth }))
vi.mock('../features/forum/api/forumApi', () => ({
  getForumPostById: vi.fn(), updatePost: vi.fn(), getPostLinkCandidates: vi.fn(),
  addPostAttachments: vi.fn(), removePostAttachment: vi.fn(), keepPostAttachment: vi.fn(),
}))
vi.mock('../components/TagAutocomplete', () => ({
  TagAutocomplete: () => <div>Tag picker</div>,
  buildTagSelection: vi.fn(),
  orderInstitutions: (tags: unknown[]) => tags,
}))

const post: ForumPostResponseDto = {
  id: 7, title: 'Local discussion', content: 'Original content', authorId: 1, authorUsername: 'author',
  tags: [], tagItems: [], moderationStatus: 'APPROVED', moderationNote: null, attachments: [],
  createdAt: null, updatedAt: null, editedAt: null, replyCount: 0,
}

beforeEach(() => {
  vi.clearAllMocks()
  auth.session = { user: { id: 1 } }
  auth.role = 'CONTRIBUTOR'
  vi.mocked(getForumPostById).mockResolvedValue(post)
})

const renderPage = (props: Partial<Parameters<typeof EditPostPage>[0]> = {}) =>
  render(<EditPostPage postId={7} backLabel="Forum" onBack={vi.fn()} onSaved={vi.fn()} {...props} />)

it('prefills the post and submits the edit', async () => {
  vi.mocked(updatePost).mockResolvedValue({ ...post, content: 'Edited content' })
  const onSaved = vi.fn()
  renderPage({ onSaved })
  const content = await screen.findByRole('textbox', { name: 'Content' })
  expect(screen.getByRole('textbox', { name: 'Title' })).toHaveValue(post.title)
  expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled()
  await userEvent.clear(content)
  await userEvent.type(content, 'Edited content')
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))
  expect(updatePost).toHaveBeenCalledWith(7, { title: post.title, content: 'Edited content' })
  expect(onSaved).toHaveBeenCalled()
})

it('refuses an empty title and shows server errors', async () => {
  vi.mocked(updatePost).mockRejectedValue(new Error('boom'))
  renderPage()
  const title = await screen.findByRole('textbox', { name: 'Title' })
  await userEvent.clear(title)
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))
  expect(screen.getByRole('alert')).toHaveTextContent('Post title cannot be empty.')
  expect(updatePost).not.toHaveBeenCalled()
  await userEvent.type(title, 'New title')
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))
  expect(await screen.findByRole('alert')).toBeInTheDocument()
})

it.each([
  ['another contributor', { id: 2 }, 'CONTRIBUTOR' as const, 'APPROVED' as const, 'You cannot edit this post.'],
  ['a rejected post', { id: 1 }, 'CONTRIBUTOR' as const, 'REJECTED' as const, 'A rejected post can no longer be edited.'],
])('shows no form for %s', async (_name, user, role, status, message) => {
  auth.session = { user }
  auth.role = role
  vi.mocked(getForumPostById).mockResolvedValue({ ...post, moderationStatus: status })
  renderPage()
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(screen.queryByRole('textbox', { name: 'Title' })).not.toBeInTheDocument()
})

it('lets an admin edit another author\'s post and goes back with the given label', async () => {
  auth.session = { user: { id: 9 } }
  auth.role = 'ADMIN'
  const onBack = vi.fn()
  renderPage({ backLabel: 'Post', onBack })
  expect(await screen.findByRole('textbox', { name: 'Title' })).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '← Post' }))
  expect(onBack).toHaveBeenCalled()
})

const file = (id: number, filename: string, revisionState: 'PENDING_ADD' | 'PENDING_REMOVE' | null = null) => ({
  id, filename, mimeType: 'audio/mpeg', type: 'AUDIO' as const, sizeBytes: 2048, createdAt: null, revisionState,
})

it('removes, keeps and adds files without touching the text', async () => {
  vi.mocked(getForumPostById).mockResolvedValue({
    ...post, attachments: [file(1, 'old.mp3'), file(2, 'gone.mp3', 'PENDING_REMOVE'), file(3, 'new.mp3', 'PENDING_ADD')],
  })
  vi.mocked(removePostAttachment).mockResolvedValue(post)
  vi.mocked(keepPostAttachment).mockResolvedValue(post)
  vi.mocked(addPostAttachments).mockResolvedValue(post)
  const onSaved = vi.fn()
  const { container } = renderPage({ onSaved })

  expect(await screen.findByText('Awaiting approval')).toBeInTheDocument()
  expect(screen.getByText('Will be removed')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled()

  await userEvent.click(screen.getByRole('button', { name: 'Remove old.mp3' }))
  await userEvent.click(screen.getByRole('button', { name: 'Keep gone.mp3' }))
  const upload = new File(['x'], 'talk.mp3', { type: 'audio/mpeg' })
  await userEvent.upload(container.querySelector('input[type="file"]') as HTMLInputElement, upload)
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

  expect(keepPostAttachment).toHaveBeenCalledWith(7, 2)
  expect(removePostAttachment).toHaveBeenCalledWith(7, 1)
  expect(addPostAttachments).toHaveBeenCalledWith(7, [upload])
  expect(updatePost).not.toHaveBeenCalled()
  expect(onSaved).toHaveBeenCalled()
})

it('counts kept files towards the limit of five', async () => {
  vi.mocked(getForumPostById).mockResolvedValue({
    ...post, attachments: [1, 2, 3, 4, 5].map((id) => file(id, `f${id}.mp3`)),
  })
  renderPage()
  expect(await screen.findByText('5/5')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Remove f1.mp3' }))
  expect(screen.getByText('4/5')).toBeInTheDocument()
})

it('refuses to leave a post without text and files', async () => {
  vi.mocked(getForumPostById).mockResolvedValue({ ...post, attachments: [file(1, 'only.mp3')] })
  renderPage()
  await userEvent.clear(await screen.findByRole('textbox', { name: 'Content' }))
  await userEvent.click(screen.getByRole('button', { name: 'Remove only.mp3' }))
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))
  expect(screen.getByRole('alert')).toHaveTextContent('Keep some text or at least one media attachment.')
  expect(removePostAttachment).not.toHaveBeenCalled()
})

it('sends the links only when they change', async () => {
  const web = { targetType: null, targetId: null, url: 'https://example.com/syllabus', label: 'Syllabus' }
  vi.mocked(getForumPostById).mockResolvedValue({ ...post, links: [web] })
  vi.mocked(updatePost).mockResolvedValue(post)
  renderPage()
  const remove = await screen.findByRole('button', { name: 'Remove link: Syllabus' })
  expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled()
  await userEvent.click(remove)
  await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))
  expect(updatePost).toHaveBeenCalledWith(7, { title: post.title, content: post.content, links: [] })
})
