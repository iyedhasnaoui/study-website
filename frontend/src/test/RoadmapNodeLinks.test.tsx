import { fireEvent, render, screen, within } from '@testing-library/react'
import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { getLinkCandidates } from '../features/roadmap/api/roadmapApi'
import { RoadmapNodeLinkEditor, type SearchLinkCandidates } from '../features/roadmap/components/RoadmapNodeLinkEditor'
import { RoadmapNodeLinks } from '../features/roadmap/components/RoadmapNodeLinks'
import { linkHref, linkText, normalizeWebAddress, toLinkInput } from '../features/roadmap/nodeLinks'
import type { RoadmapNodeLink } from '../features/roadmap/types'

vi.mock('../features/roadmap/api/roadmapApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../features/roadmap/api/roadmapApi')>()),
  getLinkCandidates: vi.fn(),
}))

const forum: RoadmapNodeLink = { targetType: 'FORUM', targetId: 4, url: null, label: null, title: 'Exam tips', available: true }
const removed: RoadmapNodeLink = { targetType: 'MATERIAL', targetId: 9, url: null, label: null, title: null, available: false }
const web: RoadmapNodeLink = { targetType: null, targetId: null, url: 'https://www.example.com/syllabus', label: null }

describe('node link helpers', () => {
  it('accepts http(s) addresses only, adding https:// when the scheme is missing', () => {
    expect(normalizeWebAddress('  example.com/a ')).toBe('https://example.com/a')
    expect(normalizeWebAddress('http://example.com')).toBe('http://example.com')
    expect(normalizeWebAddress('javascript:alert(1)')).toBeNull()
    expect(normalizeWebAddress('ftp://example.com')).toBeNull()
    expect(normalizeWebAddress('https://')).toBeNull()
    expect(normalizeWebAddress('two words')).toBeNull()
    expect(normalizeWebAddress('')).toBeNull()
  })

  it('opens site content in place and never opens removed content', () => {
    expect(linkHref(forum)).toBe('#zitouna/forum/4')
    expect(linkHref({ ...forum, targetType: 'MATERIAL' })).toBe('#zitouna/materials/4')
    expect(linkHref({ ...forum, targetType: 'ROADMAP' })).toMatch(/roadmaps\/4$/)
    expect(linkHref(removed)).toBeNull()
    expect(linkHref({ ...web, url: 'javascript:alert(1)' })).toBeNull()
    expect(linkText(removed)).toBe('Content removed')
    expect(linkText(web)).toBe('example.com')
  })

  it('sends only what the server stores', () => {
    expect(toLinkInput(forum)).toEqual({ targetType: 'FORUM', targetId: 4, url: null, label: null })
    expect(toLinkInput({ ...web, label: '  ' })).toEqual({ targetType: null, targetId: null, url: web.url, label: null })
  })
})

describe('RoadmapNodeLinks', () => {
  it('lists links; web links open in a new tab without access to this page', () => {
    render(<RoadmapNodeLinks links={[forum, removed, { ...web, label: 'Syllabus' }]} />)
    const list = screen.getByRole('region', { name: 'Links' })

    expect(within(list).getByRole('link', { name: 'Forum: Exam tips' })).toHaveAttribute('href', '#zitouna/forum/4')
    expect(within(list).getByText('Content removed').tagName).toBe('SPAN')
    const external = within(list).getByRole('link', { name: /Syllabus/ })
    expect(external).toHaveAttribute('target', '_blank')
    expect(external).toHaveAttribute('rel', 'noopener noreferrer')
    // Grouped like the feature doc: site content inside the tag, web pages outside it.
    expect(within(list).getByText('Inside the tag')).toBeInTheDocument()
    expect(within(list).getByText('Outside the tag')).toBeInTheDocument()
    expect(within(list).getByRole('link', { name: 'Forum: Exam tips' })).toHaveClass('roadmap-link-pill--inside')
    expect(external).toHaveClass('roadmap-link-pill--outside')
  })

  it('renders nothing without links', () => {
    const { container } = render(<RoadmapNodeLinks links={[]} />)
    expect(container).toBeEmptyDOMElement()
  })
})

// What the roadmap inspector passes: the roadmap's own candidates.
const searchRoadmap: SearchLinkCandidates = (params, signal) => getLinkCandidates(3, params, signal)

function Harness({ initial = [] as RoadmapNodeLink[] }) {
  const [links, setLinks] = useState(initial)
  return (
    <>
      <RoadmapNodeLinkEditor search={searchRoadmap} links={links} onChange={setLinks} />
      <output data-testid="links">{JSON.stringify(links.map(toLinkInput))}</output>
    </>
  )
}

const stored = () => JSON.parse(screen.getByTestId('links').textContent ?? '[]')

describe('RoadmapNodeLinkEditor', () => {
  beforeEach(() => vi.mocked(getLinkCandidates).mockReset())

  it('adds a web link with a label and refuses other schemes', () => {
    render(<Harness />)
    fireEvent.click(screen.getByRole('button', { name: '+ add a link' }))

    fireEvent.change(screen.getByLabelText('Web address'), { target: { value: 'javascript:alert(1)' } })
    fireEvent.click(screen.getByRole('button', { name: 'Add link' }))
    expect(screen.getByText(/starting with http/)).toBeInTheDocument()
    expect(stored()).toEqual([])

    fireEvent.change(screen.getByLabelText('Web address'), { target: { value: 'example.com/syllabus' } })
    fireEvent.change(screen.getByLabelText('Label (optional)'), { target: { value: 'Syllabus' } })
    fireEvent.keyDown(screen.getByLabelText('Label (optional)'), { key: 'Enter' })
    expect(stored()).toEqual([{ targetType: null, targetId: null, url: 'https://example.com/syllabus', label: 'Syllabus' }])
  })

  it('picks site content sharing the roadmap tags, or anything with the filter off', async () => {
    vi.mocked(getLinkCandidates).mockResolvedValue([
      { targetType: 'FORUM', targetId: 4, title: 'Exam tips', tags: ['tum'] },
      { targetType: 'FAQ', targetId: 2, title: 'When is the deadline?', tags: ['tum'] },
    ])
    render(<Harness initial={[forum]} />)
    fireEvent.click(screen.getByRole('button', { name: '+ add content' }))

    const results = await screen.findByRole('list', { name: 'Search results' })
    expect(getLinkCandidates).toHaveBeenLastCalledWith(3, { query: '', allTags: false }, expect.any(AbortSignal))
    // Already linked: offered, but cannot be added twice.
    expect(within(results).getByRole('button', { name: /Exam tips/ })).toBeDisabled()
    fireEvent.click(within(results).getByRole('button', { name: /When is the deadline/ }))
    expect(stored()).toEqual([
      { targetType: 'FORUM', targetId: 4, url: null, label: null },
      { targetType: 'FAQ', targetId: 2, url: null, label: null },
    ])

    fireEvent.click(screen.getByLabelText("Only content sharing this roadmap's tags"))
    await screen.findByRole('list', { name: 'Search results' })
    expect(getLinkCandidates).toHaveBeenLastCalledWith(3, { query: '', allTags: true }, expect.any(AbortSignal))
  })

  it('shows removed content so the editor can take it out, and stops at ten links', () => {
    const ten = Array.from({ length: 10 }, (_, index) => ({ ...web, url: `https://example.com/${index}` }))
    render(<Harness initial={[removed, ...ten.slice(1)]} />)

    expect(screen.getByText('Content removed')).toBeInTheDocument()
    expect(screen.getByText('A step can have at most 10 links.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ add a link' })).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: 'Remove link: Content removed' }))
    expect(stored()).toHaveLength(9)
    expect(screen.getByRole('button', { name: '+ add a link' })).toBeInTheDocument()
  })
})
