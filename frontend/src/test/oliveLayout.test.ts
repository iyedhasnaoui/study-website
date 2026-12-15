import { describe, expect, it } from 'vitest'

import { OLIVE_CARD_WIDTH, OLIVE_NOTE_WIDTH, OLIVE_RANK_GAP, oliveLayout, type OliveInputNode } from '../features/roadmap/olive/oliveLayout'
import { taperedOutline, branchCurve, branchWidth } from '../features/roadmap/olive/oliveBranchPath'
import type { RoadmapNodeType } from '../features/roadmap/types'

const node = (id: string, nodeType: RoadmapNodeType = 'PRIMARY', positionX = 0): OliveInputNode => ({ id, nodeType, positionX })
const edge = (source: string, target: string) => ({ source, target })

/** Horizontal span each card takes up in the layout. */
function span(layout: ReturnType<typeof oliveLayout>, id: string, width = OLIVE_CARD_WIDTH) {
  const { x } = layout.positions.get(id) as { x: number }
  return [x, x + width]
}

describe('oliveLayout', () => {
  it('grows a chain straight up from the main topic', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a', 'PRIMARY', 300), node('b', 'PRIMARY', -200)],
      [edge('r', 'a'), edge('a', 'b')],
    )
    expect(layout.rank.get('r')).toBe(0)
    expect(layout.rank.get('a')).toBe(1)
    expect(layout.rank.get('b')).toBe(2)
    const xs = ['r', 'a', 'b'].map((id) => layout.positions.get(id)?.x)
    expect(new Set(xs).size).toBe(1)
    expect(layout.positions.get('a')?.y).toBe(-OLIVE_RANK_GAP)
    expect(layout.positions.get('b')?.y).toBe(-2 * OLIVE_RANK_GAP)
  })

  it('fans a gate out around its step, in the order the author drew', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('right', 'PRIMARY', 500), node('left', 'PRIMARY', -500), node('mid', 'PRIMARY', 0)],
      [edge('r', 'right'), edge('r', 'left'), edge('r', 'mid')],
    )
    const x = (id: string) => layout.positions.get(id)?.x as number
    expect(x('left')).toBeLessThan(x('mid'))
    expect(x('mid')).toBeLessThan(x('right'))
    // Centred over the parent.
    expect((x('left') + x('right')) / 2).toBeCloseTo(x('r'))
    expect(x('mid') - x('left')).toBeGreaterThanOrEqual(OLIVE_CARD_WIDTH)
  })

  it('puts a merge above every branch that grows into it', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a', 'PRIMARY', -100), node('a2', 'PRIMARY', -100), node('b', 'PRIMARY', 100), node('m')],
      [edge('r', 'a'), edge('a', 'a2'), edge('r', 'b'), edge('a2', 'm'), edge('b', 'm')],
    )
    expect(layout.rank.get('m')).toBe(3)
    expect(layout.merges).toEqual(new Set(['m']))
    const x = (id: string) => layout.positions.get(id)?.x as number
    // Between its two parents.
    expect(x('m')).toBeCloseTo((x('a2') + x('b')) / 2)
  })

  it('keeps optional steps in the tree like any other step', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('o', 'OPTIONAL', 200)],
      [edge('r', 'a'), edge('r', 'o')],
    )
    expect(layout.rank.get('o')).toBe(1)
    expect(layout.sideNotes.size).toBe(0)
  })

  it('hangs a note beside its step instead of above it, and leaves room for it', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a', 'PRIMARY', 0), node('b', 'PRIMARY', 200), node('n', 'NOTE', 50)],
      [edge('r', 'a'), edge('r', 'b'), edge('a', 'n')],
    )
    expect(layout.sideNotes.get('n')).toEqual({ parent: 'a', side: 'right' })
    expect(layout.rank.get('n')).toBe(1)
    expect(layout.positions.get('n')?.y).toBe(layout.positions.get('a')?.y)
    const [, noteRight] = span(layout, 'n', OLIVE_NOTE_WIDTH)
    const [bLeft] = span(layout, 'b')
    expect(noteRight).toBeLessThan(bLeft)
  })

  it('places 25 steps without overlapping cards in any rank', () => {
    const nodes = [node('r', 'ROOT')]
    const edges = []
    for (let i = 0; i < 4; i++) {
      nodes.push(node(`g${i}`, 'PRIMARY', i * 100))
      edges.push(edge('r', `g${i}`))
      for (let j = 0; j < 5; j++) {
        nodes.push(node(`g${i}c${j}`, 'SECONDARY', i * 100 + j))
        edges.push(edge(`g${i}`, `g${i}c${j}`))
      }
    }
    expect(nodes).toHaveLength(25)
    const layout = oliveLayout(nodes, edges)
    const byRank = new Map<number, number[][]>()
    for (const { id } of nodes) {
      const r = layout.rank.get(id) as number
      byRank.set(r, [...(byRank.get(r) ?? []), span(layout, id)])
    }
    for (const spans of byRank.values()) {
      spans.sort((a, b) => a[0] - b[0])
      for (let i = 1; i < spans.length; i++) expect(spans[i][0]).toBeGreaterThanOrEqual(spans[i - 1][1])
    }
  })

  it('parks unconnected or looping steps of a draft in a row above the tree', () => {
    const layout = oliveLayout(
      [node('r', 'ROOT'), node('a'), node('x'), node('y')],
      [edge('r', 'a'), edge('x', 'y'), edge('y', 'x')],
    )
    expect(layout.rank.get('x')).toBe(2)
    expect(layout.rank.get('y')).toBe(2)
    expect(layout.positions.size).toBe(4)
  })
})

describe('olive branch outline', () => {
  it('thins with rank and never vanishes', () => {
    expect(branchWidth(0)).toBeGreaterThan(branchWidth(1))
    expect(branchWidth(20)).toBe(2.5)
  })

  it('draws a closed outline without NaN, even for a zero-length branch', () => {
    const outline = taperedOutline(branchCurve({ x: 0, y: 0 }, { x: 0, y: 0 }), 4, 2)
    expect(outline).not.toContain('NaN')
    expect(outline.endsWith('Z')).toBe(true)
  })
})
