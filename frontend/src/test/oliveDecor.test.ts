import { describe, expect, it } from 'vitest'

import { trunkWidth } from '../features/roadmap/olive/oliveBranchPath'
import { MAX_OLIVE_CLUSTERS, MAX_SHOOTS, MAX_TWIGS, SHOOT_VARIANTS, type OliveDecor, type Rect } from '../features/roadmap/olive/oliveDecor'
import { OLIVE_CROWN_ID } from '../features/roadmap/olive/oliveGraph'
import { OLIVE_CARD_WIDTH, OLIVE_SIDE_WIDTH, type OliveLayout } from '../features/roadmap/olive/oliveLayout'
import { cases, flowOf, graphOf } from './oliveDecorFixtures'

type Pt = { x: number; y: number }

function distanceToPolyline(p: Pt, line: Pt[]): number {
  let best = Infinity
  for (let i = 1; i < line.length; i++) {
    const a = line[i - 1]
    const b = line[i]
    const dx = b.x - a.x
    const dy = b.y - a.y
    const k = Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy || 1)))
    best = Math.min(best, Math.hypot(p.x - (a.x + k * dx), p.y - (a.y + k * dy)))
  }
  return best
}

function cardRects(layout: OliveLayout): Rect[] {
  return [...layout.positions].map(([id, p]) => ({
    ...p,
    width: layout.role.get(id) === 'side' ? OLIVE_SIDE_WIDTH : OLIVE_CARD_WIDTH,
    height: layout.heights.get(id) as number,
  }))
}

const inRect = (r: Rect, p: Pt) => p.x > r.x && p.x < r.x + r.width && p.y > r.y && p.y < r.y + r.height

function numbersOf(decor: OliveDecor): number[] {
  const inPaths = [decor.blobs, decor.stems, ...decor.twigs.map((t) => t.d)].flatMap((d) => d.match(/-?\d+(\.\d+)?|NaN|Infinity/g)?.map(Number) ?? [])
  return [
    ...Object.values(decor.origin),
    ...Object.values(decor.bounds),
    decor.bareBelow,
    ...decor.twigs.flatMap((t) => [t.width, ...t.path.flatMap((p) => [p.x, p.y])]),
    ...decor.shoots.flatMap((s) => [s.x, s.y, s.rotate, s.scale]),
    ...decor.olives.flatMap((o) => [o.x, o.y, o.angle]),
    ...inPaths,
  ]
}

describe.each(Object.keys(cases))('oliveDecor: %s', (name) => {
  const graph = cases[name]()
  const { decor, layout, crown, nodes } = flowOf(graph)
  const cards = cardRects(layout)

  it('has foliage, all finite, within the caps', () => {
    expect(decor).toBeDefined()
    const d = decor as OliveDecor
    expect(d.twigs.length).toBeGreaterThan(0)
    expect(d.shoots.length).toBeGreaterThan(0)
    expect(numbersOf(d).every(Number.isFinite)).toBe(true)
    expect(d.twigs.length).toBeLessThanOrEqual(MAX_TWIGS)
    expect(d.shoots.length).toBeLessThanOrEqual(MAX_SHOOTS)
    expect(d.olives.length).toBeLessThanOrEqual(MAX_OLIVE_CLUSTERS * 3)
    expect(d.shoots.every((s) => s.variant >= 0 && s.variant < SHOOT_VARIANTS.length)).toBe(true)
  })

  it('grows every twig from the routed wood or the top step, and every shoot from a twig', () => {
    const d = decor as OliveDecor
    const topEdges = cards.map((c) => ({ c, near: (p: Pt) => p.x >= c.x - 1 && p.x <= c.x + c.width + 1 && Math.abs(p.y - (c.y - 0.5)) < 1 }))
    for (const twig of d.twigs) {
      const start = twig.path[0]
      const onWood = d.wood.some((line) => distanceToPolyline(start, line) <= 3)
      const onTopStep = twig.leader && topEdges.some((e) => e.near(start))
      expect(onWood || onTopStep).toBe(true)
    }
    for (const shoot of d.shoots) {
      expect(d.twigs.some((t) => distanceToPolyline(shoot, t.path) <= 2)).toBe(true)
    }
  })

  it('keeps twigs, shoots and olives off the cards and off the bare lower trunk', () => {
    const d = decor as OliveDecor
    const points = [...d.twigs.flatMap((t) => t.path), ...d.shoots, ...d.olives]
    for (const p of points) {
      expect(cards.some((c) => inRect(c, p))).toBe(false)
      expect(p.y).toBeLessThan(d.bareBelow)
    }
  })

  it('is deterministic and does not touch fit-to-view', () => {
    expect(flowOf(graph).decor).toEqual(decor)
    expect(flowOf(cases[name]()).decor).toEqual(decor)
    expect(crown?.width).toBe(1)
    expect(crown?.height).toBe(1)
    expect(crown?.zIndex).toBeLessThan(0)
    expect(flowOf(graph).firstView.some((n) => n.id === OLIVE_CROWN_ID)).toBe(false)
    expect(nodes.length).toBeGreaterThan(0)
  })
})

describe('oliveDecor: seeds and structure', () => {
  it('draws a different picture for a different roadmap', () => {
    const a = flowOf(cases.mixed25()).decor
    const b = flowOf({ ...cases.mixed25(), roadmapId: 2 }).decor
    expect(a?.shoots).not.toEqual(b?.shoots)
  })

  it('has no foliage for a lone main topic', () => {
    expect(flowOf(graphOf([['r', 'ROOT']], [])).decor).toBeUndefined()
  })

  it('crowns a wide fork across all three strands', () => {
    const { decor, layout } = flowOf(cases.fork3())
    const xs = cardRects(layout).flatMap((c) => [c.x, c.x + c.width])
    expect(Math.min(...((decor as OliveDecor).shoots.map((s) => s.x)))).toBeLessThan(Math.min(...xs) + OLIVE_CARD_WIDTH)
    expect((decor as OliveDecor).shoots.length).toBeGreaterThan(8)
  })

  it('puts foliage along a long chain, not only at its top', () => {
    const { decor } = flowOf(cases.chain22())
    const ys = (decor as OliveDecor).shoots.map((s) => s.y)
    expect(Math.max(...ys) - Math.min(...ys)).toBeGreaterThan(1000)
  })

  it('thins the trunk steadily from the base up', () => {
    for (let rank = 1; rank < 30; rank++) expect(trunkWidth(rank)).toBeLessThanOrEqual(trunkWidth(rank - 1))
    expect(trunkWidth(0)).toBeGreaterThan(trunkWidth(20))
    expect(trunkWidth(40)).toBeGreaterThanOrEqual(6)
  })
})
