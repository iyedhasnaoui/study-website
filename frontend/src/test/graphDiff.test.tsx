import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { graphHighlight, isGraphUnchanged, readGraphDiff } from '../features/zitouna/graphDiff'
import { RoadmapGraphDiff } from '../features/zitouna/components/ReviewDiff'

const raw = {
  addedNodes: [{ id: -1, title: 'Step C', nodeType: 'PRIMARY', changes: [] }],
  removedNodes: [{ id: 7, title: 'Step B', nodeType: 'SECONDARY', changes: [] }],
  changedNodes: [{
    id: 5, title: 'Step A renamed', nodeType: 'OPTIONAL', changes: [
      { field: 'title', before: 'Step A', after: 'Step A renamed' },
      { field: 'subtitle', before: null, after: 'why' },
      { field: 'notes', before: 'Read chapter one', after: 'Read chapter two' },
      { field: 'type', before: 'PRIMARY', after: 'OPTIONAL' },
      { field: 'gate', before: 'false', after: 'true' },
      { field: 'position', before: null, after: null },
      { field: 'unknown', before: 'x', after: 'y' },
    ],
  }],
  addedEdges: [{ sourceId: 5, sourceTitle: 'Step A renamed', targetId: -1, targetTitle: 'Step C' }],
  removedEdges: [{ sourceId: 5, sourceTitle: 'Step A', targetId: 7, targetTitle: 'Step B' }],
}

describe('readGraphDiff', () => {
  it('reads the review details and drops what it does not know', () => {
    const diff = readGraphDiff(raw)!
    expect(diff.addedNodes.map(node => node.id)).toEqual([-1])
    expect(diff.changedNodes[0].changes.map(change => change.field))
      .toEqual(['title', 'subtitle', 'notes', 'type', 'gate', 'position'])
    expect(graphHighlight(diff)).toEqual({ added: [-1], changed: [5] })
    expect(isGraphUnchanged(diff)).toBe(false)
  })

  it('treats a missing diff as none and empty lists as unchanged', () => {
    expect(readGraphDiff(undefined)).toBeNull()
    expect(readGraphDiff(null)).toBeNull()
    expect(isGraphUnchanged(readGraphDiff({})!)).toBe(true)
  })
})

describe('RoadmapGraphDiff', () => {
  it('lists steps and connections added, removed and changed', () => {
    render(<RoadmapGraphDiff diff={readGraphDiff(raw)!} />)
    const region = screen.getByRole('region', { name: 'Graph, changes' })

    const added = within(region).getByRole('heading', { name: 'Steps added' }).nextElementSibling as HTMLElement
    expect(within(added).getByText('Step C').closest('ins')).not.toBeNull()
    expect(within(added).getByText('Core step')).toBeInTheDocument()

    const removed = within(region).getByRole('heading', { name: 'Steps removed' }).nextElementSibling as HTMLElement
    expect(within(removed).getByText('Step B').closest('del')).not.toBeNull()

    const changed = within(region).getByRole('heading', { name: 'Steps changed' }).nextElementSibling as HTMLElement
    expect(within(changed).getByText('Title')).toBeInTheDocument()
    expect(within(changed).getByText('Step A', { selector: 'del' })).toBeInTheDocument()
    expect(within(changed).getByText('Core step', { selector: 'del' })).toBeInTheDocument()
    expect(within(changed).getByText('Optional', { selector: 'ins' })).toBeInTheDocument()
    expect(within(changed).getByText('No gate', { selector: 'del' })).toBeInTheDocument()
    expect(within(changed).getByText('Gate', { selector: 'ins' })).toBeInTheDocument()
    expect(within(changed).getByText('Moved on the board')).toBeInTheDocument()
    expect(within(changed).getByText('(empty)')).toBeInTheDocument()

    const newLinks = within(region).getByRole('heading', { name: 'Connections added' }).nextElementSibling as HTMLElement
    expect(newLinks.querySelector('ins')).toHaveTextContent('Step A renamed → leads to Step C')
    const goneLinks = within(region).getByRole('heading', { name: 'Connections removed' }).nextElementSibling as HTMLElement
    expect(goneLinks.querySelector('del')).toHaveTextContent('Step A → leads to Step B')
  })

  it('lists the links a step gains and loses, not the ones it keeps', () => {
    const diff = readGraphDiff({
      changedNodes: [{
        id: 5, title: 'Step A', nodeType: 'PRIMARY', changes: [
          { field: 'links', before: 'Forum post: Exam tips\nSyllabus (https://example.com)', after: 'Forum post: Exam tips\nFAQ: Deadline' },
        ],
      }],
    })!
    render(<RoadmapGraphDiff diff={diff} />)
    expect(screen.getByText('Links')).toBeInTheDocument()
    expect(screen.getByText('Syllabus (https://example.com)').closest('del')).not.toBeNull()
    expect(screen.getByText('FAQ: Deadline').closest('ins')).not.toBeNull()
    expect(screen.queryByText('Forum post: Exam tips')).toBeNull()
  })

  it('says when the graph is unchanged', () => {
    render(<RoadmapGraphDiff diff={readGraphDiff({})!} />)
    expect(screen.getByText('The graph is unchanged.')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Steps added' })).toBeNull()
  })
})
