import { describe, expect, it } from 'vitest'

import {
  estimateCardHeight,
  OLIVE_CARD_WIDTH,
  OLIVE_SIDE_WIDTH,
  OLIVE_TRUNK_GAP,
  OLIVE_TWIG,
  oliveEdgeKey,
  oliveLayout,
  type OliveInputNode,
  type OliveLayout,
} from '../features/roadmap/olive/oliveLayout'
import { branchCurve, taperedOutline, trunkWidth } from '../features/roadmap/olive/oliveBranchPath'
import type { RoadmapNodeType } from '../features/roadmap/types'

const node = (id: string, nodeType: RoadmapNodeType = 'PRIMARY', positionX = 0): OliveInputNode => ({ id, nodeType, positionX })
const edge = (source: string, target: string) => ({ source, target })

/** A chain root -> c1 -> ... -> cN of core steps. */
function chain(length: number) {
  const nodes = [node('r', 'ROOT')]
  const edges = []
  for (let i = 1; i <= length; i++) {
    nodes.push(node(`c${i}`))
    edges.push(edge(i === 1 ? 'r' : `c${i - 1}`, `c${i}`))
  }
  return { nodes, edges }
}

interface Box { id: string; x: number; y: number; width: number; height: number }

function box(layout: OliveLayout, id: string): Box {
  const { x, y } = layout.positions.get(id) as { x: number; y: number }
  const width = layout.role.get(id) === 'side' ? OLIVE_SIDE_WIDTH : OLIVE_CARD_WIDTH
  return { id, x, y, width, height: layout.heights.get(id) as number }
}

const centerX = (layout: OliveLayout, id: string) => box(layout, id).x + box(layout, id).width / 2
const centerY = (layout: OliveLayout, id: string) => box(layout, id).y + box(layout, id).height / 2

/** Every card has a position and no two cards overlap. */
function expectNoOverlap(layout: OliveLayout, ids: string[]) {
  const boxes = ids.map((id) => box(layout, id))
  for (let i = 0; i < boxes.length; i++) {
    for (let j = i + 1; j < boxes.length; j++) {
      const a = boxes[i]
      const b = boxes[j]
      const apart = a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
      expect(apart, `${a.id} overlaps ${b.id}`).toBe(true)
    }
  }
}

describe('oliveLayout: trunk', () => {
  it('sways a roadmap of only core steps gently left and right, the same way every time', () => {
    const { nodes, edges } = chain(5)
    const layout = oliveLayout(nodes, edges)
    expect([...layout.role.values()].every((role) => role === 'trunk')).toBe(true)
    expect(nodes.map(({ id }) => layout.rank.get(id))).toEqual([0, 1, 2, 3, 4, 5])
    expect(centerX(layout, 'r')).toBe(0)
    const offsets = ['c1', 'c2', 'c3', 'c4', 'c5'].map((id) => centerX(layout, id))
    offsets.forEach((x, i) => {
      expect(Math.abs(x)).toBeGreaterThanOrEqual(40)
      expect(Math.abs(x)).toBeLessThanOrEqual(48)
      if (i > 0) expect(Math.sign(x)).toBe(-Math.sign(offsets[i - 1]))
    })
    const again = oliveLayout(nodes, edges)
    expect([...again.positions]).toEqual([...layout.positions])
    expectNoOverlap(layout, nodes.map(({ id }) => id))
  })

  it('grows a chain of 22 core steps straight up, evenly spaced, without the trunk thinning to a twig', () => {
    const { nodes, edges } = chain(22)
    const layout = oliveLayout(nodes, edges)
    const ys = nodes.map(({ id }) => box(layout, id).y)
    for (let i = 1; i < ys.length; i++) {
      const lower = box(layout, nodes[i - 1].id)
      expect(ys[i]).toBeLessThan(ys[i - 1])
      expect(lower.y - (ys[i] + box(layout, nodes[i].id).height)).toBe(OLIVE_TRUNK_GAP)
    }
    expect(trunkWidth(21)).toBeGreaterThanOrEqual(5)
    expect(trunkWidth(0)).toBeGreaterThan(trunkWidth(5))
    expectNoOverlap(layout, nodes.map(({ id }) => id))
  })

  it('keeps an optional step between two core steps on the trunk', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('o', 'OPTIONAL', 300), node('b'), node('s', 'SECONDARY', 100)],
      [edge('r', 'a'), edge('a', 'o'), edge('o', 'b'), edge('a', 's')],
    )
    expect(layout.role.get('o')).toBe('trunk')
    expect(['a', 'o', 'b'].map((id) => layout.rank.get(id))).toEqual([1, 2, 3])
    // Side items exist, so no sway: the trunk is the centre line.
    expect(['r', 'a', 'o', 'b'].map((id) => centerX(layout, id))).toEqual([0, 0, 0, 0])
    expect(layout.edgeKind.get(oliveEdgeKey('a', 'o'))).toBe('trunk')
    expect(layout.edgeKind.get(oliveEdgeKey('o', 'b'))).toBe('trunk')
    expect(layout.role.get('s')).toBe('side')
  })

  it.each([2, 3])('splits the trunk at a gate into %i side-by-side strands that merge again', (count) => {
    const nodes = [node('r', 'ROOT'), node('g'), node('m')]
    const edges = [edge('r', 'g')]
    const heads: string[] = []
    for (let i = 0; i < count; i++) {
      // Drawn right to left, to check the author's order is kept.
      nodes.push(node(`s${i}`, 'PRIMARY', 500 - i * 200), node(`s${i}b`, 'PRIMARY', 500 - i * 200))
      edges.push(edge('g', `s${i}`), edge(`s${i}`, `s${i}b`), edge(`s${i}b`, 'm'))
      heads.push(`s${i}`)
    }
    // One strand carries a side item, so it needs more room.
    nodes.push(node('note', 'NOTE', 900))
    edges.push(edge('s0b', 'note'))
    const layout = oliveLayout(nodes, edges)

    expect(layout.merges).toEqual(new Set(['m']))
    const xs = heads.map((id) => centerX(layout, id))
    const ordered = [...xs].sort((a, b) => b - a)
    expect(xs).toEqual(ordered)
    // Straight strands.
    heads.forEach((id) => expect(centerX(layout, `${id}b`)).toBe(centerX(layout, id)))
    // Centred on the gate, and the merge over its parents, above all of them.
    expect((xs[0] + xs[xs.length - 1]) / 2).toBeCloseTo(centerX(layout, 'g'))
    expect(centerX(layout, 'm')).toBeCloseTo(heads.reduce((sum, id) => sum + centerX(layout, `${id}b`), 0) / count)
    heads.forEach((id) => expect(layout.rank.get('m')).toBeGreaterThan(layout.rank.get(`${id}b`) as number))
    // Strands keep at least 32px between them, side columns included.
    const room = (strand: number, side: 'left' | 'right') =>
      OLIVE_CARD_WIDTH / 2 + (strand === 0 && layout.sideItems.get('note')?.side === side ? OLIVE_TWIG + OLIVE_SIDE_WIDTH : 0)
    for (let i = 0; i + 1 < count; i++) {
      expect(xs[i] - room(i, 'left') - (xs[i + 1] + room(i + 1, 'right'))).toBeGreaterThanOrEqual(32)
    }
    expectNoOverlap(layout, nodes.map(({ id }) => id))
  })
})

describe('oliveLayout: side items', () => {
  it('stacks 7 side items beside their step, alternating sides, and lifts the next step above them', () => {
    const nodes = [node('r', 'ROOT'), node('a'), node('b')]
    const edges = [edge('r', 'a'), edge('a', 'b')]
    for (let i = 0; i < 7; i++) {
      nodes.push(node(`x${i}`, i % 3 === 0 ? 'NOTE' : 'SECONDARY', 10 + i))
      edges.push(edge('a', `x${i}`))
    }
    const layout = oliveLayout(nodes, edges)
    const sides = Array.from({ length: 7 }, (_, i) => layout.sideItems.get(`x${i}`)?.side)
    expect(sides.filter((side) => side === 'right')).toHaveLength(4)
    expect(sides.filter((side) => side === 'left')).toHaveLength(3)
    expect(sides[0]).toBe('right')
    expect(sides[1]).toBe('left')

    for (const side of ['left', 'right'] as const) {
      const ids = Array.from({ length: 7 }, (_, i) => `x${i}`).filter((id) => layout.sideItems.get(id)?.side === side)
      const top = Math.min(...ids.map((id) => box(layout, id).y))
      const bottom = Math.max(...ids.map((id) => box(layout, id).y + box(layout, id).height))
      // Centred on the card.
      expect((top + bottom) / 2).toBeCloseTo(centerY(layout, 'a'))
      // The next step sits above the stack, with bare trunk between.
      expect(box(layout, 'b').y + box(layout, 'b').height + OLIVE_TRUNK_GAP).toBeLessThanOrEqual(top)
      ids.forEach((id, index) => expect(layout.sideItems.get(id)).toMatchObject({ anchor: 'a', depth: 0, index, count: ids.length }))
    }
    expectNoOverlap(layout, nodes.map(({ id }) => id))
  })

  it('hangs a note on a twig beside its step', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('n', 'NOTE', 50)],
      [edge('r', 'a'), edge('a', 'n')],
    )
    expect(layout.role.get('n')).toBe('side')
    expect(layout.sideItems.get('n')).toMatchObject({ anchor: 'a', parent: 'a', side: 'right', depth: 0 })
    expect(layout.edgeKind.get(oliveEdgeKey('a', 'n'))).toBe('twig')
    expect(box(layout, 'n').x).toBe(box(layout, 'a').x + OLIVE_CARD_WIDTH + OLIVE_TWIG)
    expect(centerY(layout, 'n')).toBeCloseTo(centerY(layout, 'a'))
  })

  it('puts a sub step\'s own children below it in the same column', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('s', 'SECONDARY', -100), node('s1', 'SECONDARY', -120), node('s2', 'NOTE', -80)],
      [edge('r', 'a'), edge('a', 's'), edge('s', 's1'), edge('s', 's2')],
    )
    expect(layout.sideItems.get('s')).toMatchObject({ side: 'left', depth: 0 })
    for (const child of ['s1', 's2']) {
      expect(layout.sideItems.get(child)).toMatchObject({ anchor: 'a', parent: 's', side: 'left', depth: 1 })
      expect(box(layout, child).x).toBe(box(layout, 's').x)
      expect(box(layout, child).y).toBeGreaterThan(box(layout, 's').y)
      expect(layout.edgeKind.get(oliveEdgeKey('s', child))).toBe('subtwig')
    }
    expect(box(layout, 's1').y).toBeLessThan(box(layout, 's2').y)
    expectNoOverlap(layout, ['r', 'a', 's', 's1', 's2'])
  })

  it('hangs a side item with two trunk parents on the lower one, and links the other', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('b'), node('s', 'SECONDARY')],
      [edge('r', 'a'), edge('a', 'b'), edge('b', 's'), edge('a', 's')],
    )
    expect(layout.sideItems.get('s')?.anchor).toBe('a')
    expect(layout.edgeKind.get(oliveEdgeKey('a', 's'))).toBe('twig')
    expect(layout.edgeKind.get(oliveEdgeKey('b', 's'))).toBe('link')
  })

  it('places 25 mixed steps without overlap, narrow enough for a phone outside forks', () => {
    const nodes = [node('r', 'ROOT')]
    const edges = []
    const types: RoadmapNodeType[] = ['SECONDARY', 'NOTE', 'OPTIONAL']
    let previous = 'r'
    for (let i = 0; i < 6; i++) {
      nodes.push(node(`c${i}`))
      edges.push(edge(previous, `c${i}`))
      previous = `c${i}`
      for (let j = 0; j < 2; j++) {
        nodes.push({ ...node(`c${i}x${j}`, types[(i + j) % 3], j), text: { title: 'A fairly long title for a side item', description: 'With a subtitle', gate: false, hasLink: false } })
        edges.push(edge(`c${i}`, `c${i}x${j}`))
      }
    }
    // A fork with a merge, and a sub step with a child.
    nodes.push(node('f1', 'PRIMARY', -1), node('f2', 'PRIMARY', 1), node('m'), node('d', 'SECONDARY', 5))
    edges.push(edge(previous, 'f1'), edge(previous, 'f2'), edge('f1', 'm'), edge('f2', 'm'), edge('c0x0', 'd'))
    nodes.push(node('fo', 'OPTIONAL', -5), node('mn', 'NOTE', 5))
    edges.push(edge('f1', 'fo'), edge('m', 'mn'))
    expect(nodes).toHaveLength(25)
    const layout = oliveLayout(nodes, edges)
    expect([...layout.role.values()].filter((role) => role === 'spare')).toHaveLength(0)
    expectNoOverlap(layout, nodes.map(({ id }) => id))
    // A trunk step with both side columns: 160 + 2 * (28 + 120) = 456px.
    for (let i = 0; i < 6; i++) {
      const row = [`c${i}`, `c${i}x0`, `c${i}x1`].map((id) => box(layout, id))
      expect(Math.max(...row.map((b) => b.x + b.width)) - Math.min(...row.map((b) => b.x))).toBeLessThanOrEqual(456)
    }
  })
})

describe('oliveLayout: drafts and sizes', () => {
  it('parks unconnected or looping steps of a draft in a row above the tree', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('x'), node('y')],
      [edge('r', 'a'), edge('x', 'y'), edge('y', 'x')],
    )
    expect(layout.role.get('x')).toBe('spare')
    expect(layout.role.get('y')).toBe('spare')
    expect(layout.rank.get('x')).toBe(2)
    expect(box(layout, 'x').y + box(layout, 'x').height).toBeLessThan(box(layout, 'a').y)
    expect(layout.positions.size).toBe(4)
    expectNoOverlap(layout, ['r', 'a', 'x', 'y'])
  })

  it('reserves more height for longer text, up to the clamped lines', () => {
    const short = estimateCardHeight('PRIMARY', { title: 'Short', description: null, gate: false, hasLink: false }, OLIVE_CARD_WIDTH)
    const long = estimateCardHeight('PRIMARY', { title: 'A much longer title that wraps onto several lines', description: 'And a subtitle that wraps as well, more than once', gate: false, hasLink: true }, OLIVE_CARD_WIDTH)
    const huge = estimateCardHeight('PRIMARY', { title: 'word '.repeat(80), description: 'word '.repeat(80), gate: false, hasLink: true }, OLIVE_CARD_WIDTH)
    expect(short).toBeGreaterThanOrEqual(48)
    expect(long).toBeGreaterThan(short)
    expect(huge).toBeLessThan(160)
  })
})

describe('olive branch outline', () => {
  it('draws a closed outline without NaN, even for a zero-length branch', () => {
    const outline = taperedOutline(branchCurve({ x: 0, y: 0 }, { x: 0, y: 0 }), 4, 2)
    expect(outline).not.toContain('NaN')
    expect(outline.endsWith('Z')).toBe(true)
  })
})
