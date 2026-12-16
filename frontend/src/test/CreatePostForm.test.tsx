import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'

import { CreatePostForm } from '../features/forum/components/CreatePostForm'
import { getPostLinkCandidates } from '../features/forum/api/forumApi'
import type { TagItem } from '../components/TagAutocomplete'

vi.mock('../lib/apiClient', () => ({ getApiErrorMessage: () => 'Unable to create the post.' }))
vi.mock('../features/forum/api/forumApi', () => ({ getPostLinkCandidates: vi.fn() }))
vi.mock('../features/forum/components/MediaComposer', () => ({
  MediaComposer: () => null,
}))
vi.mock('../components/TagAutocomplete', async (importOriginal) => ({
  ...await importOriginal<typeof import('../components/TagAutocomplete')>(),
  TagAutocomplete: ({ onChange, onProposalsChange }: {
    onChange: (tags: TagItem[]) => void
    onProposalsChange?: (proposals: { name: string; field: 'TOPIC' }[]) => void
  }) => (
    <>
      <button type="button" onClick={() => onChange([{ id: 8, name: 'Algebra', field: 'TOPIC' }])}>Select approved tag</button>
      <button type="button" onClick={() => onProposalsChange?.([{ name: 'New theorem', field: 'TOPIC' }])}>Propose tag</button>
    </>
  ),
}))

it('submits tag proposals together with a new forum post', async () => {
  const onCreate = vi.fn().mockResolvedValue(undefined)
  render(<CreatePostForm onCreate={onCreate} />)

  fireEvent.change(screen.getByPlaceholderText('Title'), { target: { value: 'A new discussion' } })
  fireEvent.change(screen.getByPlaceholderText('Write your post, or leave this empty and record your experience below'), {
    target: { value: 'A useful discussion body.' },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Select approved tag' }))
  fireEvent.click(screen.getByRole('button', { name: 'Propose tag' }))
  fireEvent.click(screen.getByRole('button', { name: 'Post' }))

  await waitFor(() => expect(onCreate).toHaveBeenCalledWith(expect.objectContaining({
    tagSelection: expect.objectContaining({
      topicIds: [8],
      proposals: [{ name: 'New theorem', field: 'TOPIC' }],
    }),
  }), []))
})
it('sends the links picked for the post, searching content with the post\'s tags', async () => {
  vi.mocked(getPostLinkCandidates).mockResolvedValue([
    { targetType: 'MATERIAL', targetId: 12, title: 'Algebra summary', tags: ['Algebra'] },
  ])
  const onCreate = vi.fn().mockResolvedValue(undefined)
  render(<CreatePostForm onCreate={onCreate} />)

  fireEvent.change(screen.getByPlaceholderText('Title'), { target: { value: 'A post with links' } })
  fireEvent.change(screen.getByPlaceholderText('Write your post, or leave this empty and record your experience below'), {
    target: { value: 'See the links below.' },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Select approved tag' }))

  fireEvent.click(screen.getByRole('button', { name: '+ add content' }))
  // Enter in the search box doesn't send the post.
  fireEvent.keyDown(screen.getByPlaceholderText('Search site content'), { key: 'Enter' })
  expect(onCreate).not.toHaveBeenCalled()
  fireEvent.click(await screen.findByRole('button', { name: /Algebra summary/ }))
  expect(getPostLinkCandidates).toHaveBeenLastCalledWith(
    { query: '', allTags: false, tagIds: [8], postId: undefined }, expect.any(AbortSignal))

  fireEvent.click(screen.getByRole('button', { name: '+ add a link' }))
  fireEvent.change(screen.getByLabelText('Web address'), { target: { value: 'example.com/syllabus' } })
  fireEvent.click(screen.getByRole('button', { name: 'Add link' }))

  fireEvent.click(screen.getByRole('button', { name: 'Post' }))
  await waitFor(() => expect(onCreate).toHaveBeenCalledWith(expect.objectContaining({
    links: [
      { targetType: 'MATERIAL', targetId: 12, url: null, label: null },
      { targetType: null, targetId: null, url: 'https://example.com/syllabus', label: null },
    ],
  }), []))
})
