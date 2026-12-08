import { fireEvent, render, screen } from '@testing-library/react'
import { afterAll, beforeAll, expect, it, vi } from 'vitest'

import { RoadmapGraphEditor } from '../features/roadmap/components/RoadmapGraphEditor'
import type { RoadmapGraphResponseDto, RoadmapNodeType } from '../features/roadmap/types'

// React Flow needs these browser APIs, which jsdom does not provide.
beforeAll(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} })
  vi.stubGlobal('DOMMatrixReadOnly', class { m22 = 1 })
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
})
afterAll(() => vi.unstubAllGlobals())

const node = (id: number, title: string, nodeType: RoadmapNodeType) => ({
  id, roadmapId: 1, title, description: null, content: null, nodeType,
  positionX: id * 200, positionY: 0, gate: false, linkedRoadmapId: null,
})

const graph: RoadmapGraphResponseDto = {
  roadmapId: 1,
  title: 'Algebra',
  description: null,
  authorId: 7,
  authorUsername: 'student',
  createdAt: null,
  updatedAt: null,
  nodes: [node(1, 'Start', 'ROOT'), node(2, 'Vectors', 'PRIMARY')],
  edges: [],
  advisories: [],
  tags: [],
}

it('shows the top bar, save state and problems, and edits a node in the overlay', async () => {
  render(<RoadmapGraphEditor roadmapId={1} graph={graph} canEdit topBar={<p>Bar content</p>} />)

  expect(screen.getByText('Bar content')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Saved' })).toBeDisabled()
  expect(screen.getByText('Fix before saving')).toBeInTheDocument()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

  fireEvent.click(await screen.findByText('Vectors'))
  // The panel opens once the board has moved to the node.
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(await screen.findByRole('dialog', { name: 'Core step details' })).toBeInTheDocument()

  fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Matrices' } })
  expect(screen.getByRole('button', { name: 'Save graph' })).toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: 'Close' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})
