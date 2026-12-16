import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { diffTags, diffText, type DiffPart } from '../features/zitouna/reviewDiff'
import ReviewDiff from '../features/zitouna/components/ReviewDiff'
import { QueueItemDetails } from '../features/zitouna/components/QueueItemDetails'

const joined = (parts: DiffPart[], kind: DiffPart['kind'] | 'old' | 'new') => parts
  .filter(part => kind === 'old' ? part.kind !== 'added' : kind === 'new' ? part.kind !== 'removed' : part.kind === kind)
  .map(part => part.text).join('')

describe('diffText', () => {
  it('handles empty and identical text', () => {
    expect(diffText('', '')).toEqual([])
    expect(diffText('same text', 'same text')).toEqual([{ kind: 'same', text: 'same text' }])
    expect(diffText('', 'new')).toEqual([{ kind: 'added', text: 'new' }])
    expect(diffText('old', '')).toEqual([{ kind: 'removed', text: 'old' }])
  })

  it('marks changed words and keeps the rest, removed before added', () => {
    const parts = diffText('The quick brown fox', 'The slow brown fox')!
    expect(parts).toEqual([
      { kind: 'same', text: 'The ' },
      { kind: 'removed', text: 'quick' },
      { kind: 'added', text: 'slow' },
      { kind: 'same', text: ' brown fox' },
    ])
  })

  it('joins neighbouring changed words into one stretch', () => {
    const parts = diffText('one cat sat here', 'one dog ran here')!
    expect(parts.filter(part => part.kind === 'removed')).toEqual([{ kind: 'removed', text: 'cat sat' }])
    expect(parts.filter(part => part.kind === 'added')).toEqual([{ kind: 'added', text: 'dog ran' }])
  })

  it('rebuilds both texts, line breaks included', () => {
    const before = 'First line\n\nSecond line with words'
    const after = 'First line changed\n\nSecond line with more words\nThird'
    const parts = diffText(before, after)!
    expect(joined(parts, 'old')).toBe(before)
    expect(joined(parts, 'new')).toBe(after)
  })

  it('compares a long post with a small edit quickly', () => {
    const paragraph = 'Lorem ipsum dolor sit amet, consectetur adipiscing elit. '
    const before = paragraph.repeat(1700) // about 100,000 characters
    const at = paragraph.length * 850 // between two sentences
    const after = before.slice(0, at) + 'NEW SENTENCE. ' + before.slice(at)
    const started = performance.now()
    const parts = diffText(before, after)
    expect(performance.now() - started).toBeLessThan(2000)
    expect(parts).not.toBeNull()
    expect(joined(parts!, 'added').trim()).toContain('NEW SENTENCE')
    expect(joined(parts!, 'removed')).toBe('')
    expect(joined(parts!, 'new')).toBe(after)
  })
})

it('gives up in time on two completely different long texts', () => {
  const words = (seed: number) => Array.from({ length: 16_000 }, (_, i) => `w${(i * seed) % 9973}`).join(' ')
  const started = performance.now()
  const parts = diffText(words(7), words(13)) // about 100,000 characters each
  expect(performance.now() - started).toBeLessThan(1500)
  // Either a line-level result or null (the view then shows both versions in full).
  if (parts) expect(joined(parts, 'new')).toBe(words(13))
})

describe('diffTags', () => {
  it('splits tags into added, removed and kept', () => {
    expect(diffTags(['a', 'b'], ['b', 'c'])).toEqual({ added: ['c'], removed: ['a'], kept: ['b'] })
  })
})

describe('ReviewDiff', () => {
  it('shows changed fields with markers and folds unchanged ones', async () => {
    render(<ReviewDiff fields={[
      { kind: 'text', label: 'Title', before: 'Same title', after: 'Same title' },
      { kind: 'text', label: 'Description', before: 'Old words here', after: 'New words here' },
      { kind: 'tags', label: 'Tags', before: ['Algebra', 'TUM'], after: ['TUM', 'Analysis'] },
      { kind: 'value', label: 'Grade', before: '', after: '1.3' },
    ]} />)
    const description = screen.getByRole('region', { name: 'Description, changed' })
    expect(within(description).getByText('Old', { selector: 'del' })).toBeVisible()
    expect(within(description).getByText('New', { selector: 'ins' })).toBeVisible()
    const tags = screen.getByRole('region', { name: 'Tags, changed' })
    expect(within(tags).getByText('Added tag')).toBeInTheDocument()
    expect(within(tags).getByText('#Algebra')).toBeVisible()
    expect(within(tags).getByText(/#Analysis/)).toBeVisible()
    const grade = screen.getByRole('region', { name: 'Grade, changed' })
    expect(within(grade).getByText('(empty)')).toBeVisible()
    expect(within(grade).getByText('1.3')).toBeVisible()
    expect(screen.queryByRole('region', { name: 'Title, changed' })).toBeNull()
    await userEvent.click(screen.getByText('1 field unchanged'))
    expect(screen.getByText('Same title')).toBeVisible()
  })

  it('folds a long unchanged stretch until it is opened', async () => {
    const middle = 'word '.repeat(600)
    render(<ReviewDiff fields={[{ kind: 'text', label: 'Content', before: `Start ${middle}end`, after: `Begin ${middle}end` }]} />)
    const expand = screen.getByRole('button', { name: /Show [\d,]+ unchanged characters/ })
    await userEvent.click(expand)
    expect(screen.queryByRole('button', { name: /unchanged characters/ })).toBeNull()
  })
})

it('lists files added and removed by an edit, even with the same name', () => {
  render(<ReviewDiff fields={[
    { kind: 'files', label: 'Files', added: ['notes.pdf'], removed: ['notes.pdf'], kept: ['talk.mp3'] },
  ]} />)
  const files = screen.getByRole('region', { name: 'Files, changed' })
  expect(within(files).getByText('Added file')).toBeInTheDocument()
  expect(within(files).getByText('Removed file')).toBeInTheDocument()
  expect(within(files).getByText('talk.mp3')).toBeInTheDocument()
})

it('shows a replaced material file as "File: old → new" and lists the new file first', async () => {
  render(<QueueItemDetails area="LEARNING_MATERIAL" itemId={4} title="Notes" fullPage={false} details={{
    reviewKind: 'Edited material awaiting approval', type: 'AUDIO', tags: [], publishedTags: [],
    publishedTitle: 'Notes', filename: 'talk.mp3', publishedFilename: 'notes.pdf',
    reviewFiles: [
      { filename: 'talk.mp3', contentUrl: '/api/admin/previews/material-files/4/pending', change: 'added' },
      { filename: 'notes.pdf', contentUrl: '/api/admin/previews/material-files/4', change: 'replaced' },
    ],
  }} />)
  const file = await screen.findByRole('region', { name: 'File, changed' })
  expect(within(file).getByText('notes.pdf').closest('del')).not.toBeNull()
  expect(within(file).getByText('talk.mp3').closest('ins')).not.toBeNull()
  expect(screen.getByText('New in this edit')).toBeInTheDocument()
  expect(screen.getByText('Replaced by this edit')).toBeInTheDocument()
})

it('lists the links an edit of a post adds and removes, and a new post\'s links as pills', async () => {
  const { unmount } = render(<QueueItemDetails area="FORUM" itemId={3} title="Post" fullPage details={{
    reviewKind: 'Edited post awaiting approval', content: 'Same', publishedTitle: 'Post', publishedContent: 'Same',
    links: ['Forum post: Exam tips', 'Syllabus (https://example.com)'],
    publishedLinks: ['Syllabus (https://example.com)', 'https://old.example.com'],
  }} />)
  const links = await screen.findByRole('region', { name: 'Links, changed' })
  expect(within(links).getByText('Forum post: Exam tips').closest('ins')).not.toBeNull()
  expect(within(links).getByText('https://old.example.com').closest('del')).not.toBeNull()
  expect(within(links).queryByText('Syllabus (https://example.com)')).toBeNull()
  unmount()

  render(<QueueItemDetails area="FORUM" itemId={4} title="New post" fullPage details={{
    content: 'Body', links: ['Forum post: Exam tips'],
    linkItems: [{ targetType: 'FORUM', targetId: 9, url: null, label: null, title: 'Exam tips', available: true }],
  }} />)
  expect(screen.getByRole('link', { name: 'Forum: Exam tips' })).toHaveAttribute('href', '#zitouna/forum/9')
})
