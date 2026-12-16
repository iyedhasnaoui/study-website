import { fireEvent, render, screen } from '@testing-library/react'
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest'

import { saveRoadmapGraph } from '../features/roadmap/api/roadmapApi'
import type { FlowNode } from '../features/roadmap/components/flowGraph'
import { placeOnClassicBoard, RoadmapGraphEditor } from '../features/roadmap/components/RoadmapGraphEditor'
import type { RoadmapGraphResponseDto, RoadmapNodeType } from '../features/roadmap/types'

// React Flow needs these browser APIs, which jsdom does not provide.
beforeAll(() => {
  vi.stubGlobal('ResizeObserver', class { observe() {} unobserve() {} disconnect() {} })
  vi.stubGlobal('DOMMatrixReadOnly', class { m22 = 1 })
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
})
afterAll(() => vi.unstubAllGlobals())

// Step panels list who vouched for a step, which reads the session.
vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ session: null, canContribute: false }) }))
vi.mock('../features/roadmap/api/roadmapApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../features/roadmap/api/roadmapApi')>()),
  saveRoadmapGraph: vi.fn(),
}))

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

const chain: RoadmapGraphResponseDto = {
  ...graph,
  nodes: [node(1, 'Start', 'ROOT'), node(2, 'Vectors', 'PRIMARY'), node(3, 'Matrices', 'PRIMARY')],
  edges: [
    { id: 1, sourceNodeId: 1, targetNodeId: 2 },
    { id: 2, sourceNodeId: 2, targetNodeId: 3 },
  ] as RoadmapGraphResponseDto['edges'],
}

it('edits on the olive tree and keeps the change when switching to the classic board', async () => {
  const { rerender, container } = render(<RoadmapGraphEditor roadmapId={1} graph={chain} canEdit mode="olive" />)

  // The tree: a trunk, no dot grid, no dragging.
  expect(container.querySelector('.roadmap-board--olive')).not.toBeNull()
  expect(container.querySelector('.react-flow__node-oliveTrunk')).not.toBeNull()
  expect(container.querySelector('.react-flow__background')).toBeNull()

  fireEvent.click(await screen.findByText('Vectors'))
  fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'Vector spaces' } })
  expect(screen.getByRole('button', { name: 'Save graph' })).toBeInTheDocument()

  rerender(<RoadmapGraphEditor roadmapId={1} graph={chain} canEdit mode="classic" />)
  expect(container.querySelector('.react-flow__node-roadmapNode')).not.toBeNull()
  expect(container.querySelector('.react-flow__node-oliveTrunk')).toBeNull()
  expect(screen.getAllByText('Vector spaces').length).toBeGreaterThan(0)
  // Still unsaved: switching boards does not throw the change away.
  expect(screen.getByRole('button', { name: 'Save graph' })).toBeInTheDocument()

  rerender(<RoadmapGraphEditor roadmapId={1} graph={chain} canEdit mode="olive" />)
  expect(screen.getAllByText('Vector spaces').length).toBeGreaterThan(0)
})

it('grows a new step from the selected one on the olive tree and saves it with a classic position', async () => {
  vi.mocked(saveRoadmapGraph).mockResolvedValue(chain)
  render(<RoadmapGraphEditor roadmapId={1} graph={chain} canEdit mode="olive" />)

  fireEvent.click(await screen.findByText('Matrices'))
  fireEvent.click(screen.getByRole('button', { name: '+ Core step' }))
  fireEvent.click(screen.getByRole('button', { name: 'Save graph' }))

  const payload = vi.mocked(saveRoadmapGraph).mock.calls[0][1]
  const added = payload.nodes.find((saved) => saved.id === null)
  expect(added).toMatchObject({ nodeType: 'PRIMARY', title: 'New step', positionX: 600 })
  // Under its parent on the classic board, not on top of it.
  expect(added?.positionY).toBeGreaterThan(0)
  expect(payload.edges).toContainEqual({ sourceRef: 'n3', targetRef: added?.ref })
  expect(added?.links).toEqual([])
})

it('saves a link added in the step panel with the graph', async () => {
  vi.mocked(saveRoadmapGraph).mockClear()
  vi.mocked(saveRoadmapGraph).mockResolvedValue(chain)
  const linked = { ...chain, nodes: chain.nodes.map((entry) => entry.id !== 2 ? entry : { ...entry,
    links: [{ targetType: 'FORUM' as const, targetId: 4, url: null, label: null, title: 'Exam tips', available: true }] }) }
  render(<RoadmapGraphEditor roadmapId={1} graph={linked} canEdit />)

  fireEvent.click(await screen.findByText('Vectors'))
  await screen.findByRole('dialog', { name: 'Core step details' })
  expect(screen.getByText('Forum: Exam tips')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '+ add a link' }))
  fireEvent.change(screen.getByLabelText('Web address'), { target: { value: 'https://example.com' } })
  fireEvent.click(screen.getByRole('button', { name: 'Add link' }))
  fireEvent.click(screen.getByRole('button', { name: 'Save graph' }))

  const saved = vi.mocked(saveRoadmapGraph).mock.calls[0][1].nodes.find((entry) => entry.id === 2)
  expect(saved?.links).toEqual([
    { targetType: 'FORUM', targetId: 4, url: null, label: null },
    { targetType: null, targetId: null, url: 'https://example.com', label: null },
  ])
})

describe('placeOnClassicBoard', () => {
  const at = (id: string, x: number, y: number) => ({ id, position: { x, y }, data: {} }) as FlowNode

  it('puts a step under its parent, moving right past anything in the way', () => {
    const parent = at('a', 0, 0)
    expect(placeOnClassicBoard([parent], parent)).toEqual({ x: 0, y: 136 })
    expect(placeOnClassicBoard([parent, at('b', 0, 140)], parent)).toEqual({ x: 200, y: 136 })
  })

  it('puts a step without a parent under the whole board', () => {
    expect(placeOnClassicBoard([at('a', 50, 0), at('b', 300, 200)], null)).toEqual({ x: 50, y: 336 })
    expect(placeOnClassicBoard([], null)).toEqual({ x: 0, y: 0 })
  })
})
