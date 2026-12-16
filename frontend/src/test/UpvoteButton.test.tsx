import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, it, vi } from 'vitest'

import { UpvoteButton } from '../components/UpvoteButton'
import { PostCard } from '../features/forum/components/PostCard'
import type { ForumPostResponseDto } from '../features/forum/types'

const auth = vi.hoisted(() => ({ session: null as null | { user: { id: number } }, role: null, login: vi.fn() }))
vi.mock('../auth/AuthContext', () => ({ useAuth: () => auth }))
const votes = vi.hoisted(() => ({ upvote: vi.fn(), removeUpvote: vi.fn() }))
vi.mock('../lib/votesApi', () => votes)

beforeEach(() => {
  auth.session = null
  auth.login.mockReset()
  votes.upvote.mockReset()
  votes.removeUpvote.mockReset()
})

it('shows nothing for content that is not published', () => {
  const { container } = render(<UpvoteButton type="forum-post" id={1} upvotes={null} authorId={2} />)
  expect(container).toBeEmptyDOMElement()
})

it('asks signed-out readers to sign in', async () => {
  render(<UpvoteButton type="roadmap" id={1} upvotes={3} authorId={2} />)
  await userEvent.click(screen.getByRole('button', { name: '3 upvotes. Sign in to upvote' }))
  expect(auth.login).toHaveBeenCalled()
  expect(votes.upvote).not.toHaveBeenCalled()
})

it('shows the author their count without a button', () => {
  auth.session = { user: { id: 2 } }
  render(<UpvoteButton type="material" id={1} upvotes={1} authorId={2} />)
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  expect(screen.getByText('1 upvote')).toBeInTheDocument()
})

it('upvotes and takes the upvote back', async () => {
  auth.session = { user: { id: 5 } }
  votes.upvote.mockResolvedValue({ upvotes: 4, upvoted: true })
  votes.removeUpvote.mockResolvedValue({ upvotes: 3, upvoted: false })
  render(<UpvoteButton type="forum-reply" id={9} upvotes={3} upvoted={false} authorId={2} />)

  const button = screen.getByRole('button', { name: 'Upvote this reply (3 upvotes)' })
  expect(button).toHaveAttribute('aria-pressed', 'false')
  await userEvent.click(button)
  expect(votes.upvote).toHaveBeenCalledWith('forum-reply', 9)
  await waitFor(() => expect(button).toHaveAttribute('aria-pressed', 'true'))
  expect(button).toHaveAccessibleName('Upvote this reply (4 upvotes)')

  await userEvent.click(button)
  expect(votes.removeUpvote).toHaveBeenCalledWith('forum-reply', 9)
  await waitFor(() => expect(button).toHaveAttribute('aria-pressed', 'false'))
  expect(button).toHaveAccessibleName('Upvote this reply (3 upvotes)')
})

it('goes back to the old count when the vote fails', async () => {
  auth.session = { user: { id: 5 } }
  votes.upvote.mockRejectedValue(new Error('Too many votes. Please try again later.'))
  render(<UpvoteButton type="forum-post" id={9} upvotes={0} authorId={2} />)
  await userEvent.click(screen.getByRole('button', { name: 'Upvote this post (0 upvotes)' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Too many votes. Please try again later.')
  expect(screen.getByRole('button', { name: 'Upvote this post (0 upvotes)' })).toHaveAttribute('aria-pressed', 'false')
})

it('does not open the card when the pill is clicked', async () => {
  auth.session = { user: { id: 5 } }
  votes.upvote.mockResolvedValue({ upvotes: 1, upvoted: true })
  const onClick = vi.fn()
  render(<div onClick={onClick}><UpvoteButton type="roadmap" id={1} upvotes={0} authorId={2} /></div>)
  await userEvent.click(screen.getByRole('button', { name: /Upvote this roadmap/ }))
  expect(onClick).not.toHaveBeenCalled()
})

it('shows the count on forum feed cards', () => {
  const post: ForumPostResponseDto = { id: 7, title: 'Post', content: 'x', authorId: 1, authorUsername: 'a', tags: [],
    moderationStatus: 'APPROVED', moderationNote: null, attachments: [], createdAt: null, updatedAt: null,
    editedAt: null, replyCount: 0, upvotes: 12, upvoted: false }
  render(<PostCard post={post} onOpenPost={vi.fn()} />)
  expect(screen.getByRole('button', { name: '12 upvotes. Sign in to upvote' })).toBeInTheDocument()
})
