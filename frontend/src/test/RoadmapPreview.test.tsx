import { act, fireEvent, render, screen } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

import { RoadmapPreview } from '../features/roadmap/components/RoadmapPreview'
import type { RoadmapGraphResponseDto } from '../features/roadmap/types'

const setCenter = vi.fn()

// jsdom cannot lay a board out, so React Flow is reduced to one selecting button per node.
// Step panels list who vouched for a step, which reads the session.
vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ session: null, canContribute: false }) }))
vi.mock('@xyflow/react', async (importOriginal) => {
  const { useEffect, useState } = await import('react')
  type Node = { id: string; selected?: boolean; className?: string; position: { x: number; y: number } }
  return {
    ...(await importOriginal<typeof import('@xyflow/react')>()),
    Background: () => null,
    Controls: () => null,
    useNodesState: (initial: Node[]) => [...useState(initial), vi.fn()],
    ReactFlow: function FakeFlow({ nodes, onInit }: {
      nodes: Node[]
      onInit: (flow: unknown) => void
      children: ReactNode
    }) {
      const [, setSelected] = useState(0)
      useEffect(() => {
        onInit({ setCenter, getNode: (id: string) => nodes.find((node) => node.id === id) })
      }, []) // eslint-disable-line react-hooks/exhaustive-deps
      return nodes.map((node) => (
        <button
          key={node.id}
          className={node.className}
          onClick={() => {
            nodes.forEach((other) => { other.selected = other === node })
            setSelected((count) => count + 1)
            onInit({ setCenter, getNode: () => node })
          }}
        >
          {node.id}
        </button>
      ))
    },
  }
})

const graph = {
  nodes: [{ id: 1, title: 'Basics', nodeType: 'PRIMARY', positionX: 100, positionY: 50 }],
  edges: [],
} as unknown as RoadmapGraphResponseDto

beforeEach(() => {
  setCenter.mockReset()
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

it('shows the panel only once the board has moved to the node', async () => {
  let finish = () => {}
  setCenter.mockReturnValue(new Promise<void>((resolve) => { finish = resolve }))
  render(<RoadmapPreview graph={graph} />)

  fireEvent.click(screen.getByRole('button', { name: 'n1' }))
  expect(setCenter).toHaveBeenLastCalledWith(100, 50, { zoom: 1.1, duration: 400 })
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

  await act(async () => finish())
  expect(screen.getByRole('dialog')).toBeInTheDocument()
})

it('still shows the panel when the move is interrupted', async () => {
  vi.useFakeTimers()
  setCenter.mockReturnValue(new Promise(() => {}))
  render(<RoadmapPreview graph={graph} />)

  fireEvent.click(screen.getByRole('button', { name: 'n1' }))
  await act(() => vi.advanceTimersByTimeAsync(500))

  expect(screen.getByRole('dialog')).toBeInTheDocument()
})

it('opens a deep-linked node straight away, leaving the viewport alone', () => {
  render(<RoadmapPreview graph={graph} focusNodeId={1} />)

  expect(screen.getByRole('dialog')).toBeInTheDocument()
  expect(setCenter).not.toHaveBeenCalled()
})

it('marks the steps an edit adds or changes, and only those', () => {
  const edited = {
    nodes: [
      { id: 1, title: 'Basics', nodeType: 'ROOT', positionX: 0, positionY: 0 },
      { id: 2, title: 'Renamed', nodeType: 'PRIMARY', positionX: 0, positionY: 100 },
      { id: -1, title: 'New', nodeType: 'PRIMARY', positionX: 0, positionY: 200 },
    ],
    edges: [],
  } as unknown as RoadmapGraphResponseDto
  render(<RoadmapPreview graph={edited} highlight={{ added: [-1], changed: [2] }} />)
  expect(screen.getByRole('button', { name: 'n-1' })).toHaveClass('is-diff-added')
  expect(screen.getByRole('button', { name: 'n2' })).toHaveClass('is-diff-changed')
  expect(screen.getByRole('button', { name: 'n1' }).className).toBe('')
})

it('draws the olive tree: a trunk that cannot be picked, steps that open their panel', async () => {
  setCenter.mockResolvedValue(undefined)
  const tree = {
    nodes: [
      { id: 1, title: 'Root', nodeType: 'ROOT', positionX: 0, positionY: 0, gate: true },
      { id: 2, title: 'A', nodeType: 'PRIMARY', positionX: -100, positionY: 100 },
      { id: 3, title: 'B', nodeType: 'OPTIONAL', positionX: 100, positionY: 100 },
    ],
    edges: [{ id: 1, sourceNodeId: 1, targetNodeId: 2 }, { id: 2, sourceNodeId: 1, targetNodeId: 3 }],
  } as unknown as RoadmapGraphResponseDto
  render(<RoadmapPreview graph={tree} mode="olive" />)

  expect(screen.getByRole('button', { name: 'olive-trunk' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'n2' }))
  // Laid out automatically: the step sits one rank above the main topic, not at its stored y.
  expect(setCenter.mock.calls[0][1]).toBeLessThan(0)
  await act(async () => {})
  expect(screen.getByRole('dialog', { name: 'Core step details' })).toBeInTheDocument()
})
