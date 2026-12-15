import { sampleCurve, woodCurve, type Point, type WoodSpec } from './oliveBranchPath'
import { OLIVE_CARD_WIDTH, OLIVE_SIDE_WIDTH, type OliveLayout } from './oliveLayout'

/** Caps, so a 25-node roadmap stays a few hundred DOM elements. Thinning drops the lowest priority first. */
export const MAX_TWIGS = 140
export const MAX_SHOOTS = 260
export const MAX_BLOBS = 60
export const MAX_OLIVE_CLUSTERS = 24

/** The lowest part of the tree stays bare trunk. */
const BARE_FRACTION = 0.25
/** Distance along the wood between fine twigs (they alternate sides, so each side gets about half). */
const TWIG_SPACING = 24
const MIN_TWIG = 26
const DEG = Math.PI / 180

export interface Rect {
  x: number
  y: number
  width: number
  height: number
}

export interface DecorEdge {
  source: string
  target: string
  data: WoodSpec
}

/** A fine grey-brown twig growing from the wood (or, for a leader, from behind the top step). */
export interface DecorTwig {
  d: string
  width: number
  leader: boolean
  /** Points along the twig, for placing shoots and for tests. */
  path: Point[]
}

/** A short shoot of paired leaves growing from a twig. Drawn from one of the `SHOOT_VARIANTS`. */
export interface Shoot {
  x: number
  y: number
  rotate: number
  scale: number
  /** -1 mirrors the shoot so its droop bends toward the ground whichever way it grows. */
  flip: 1 | -1
  variant: number
  /** Drawn darker behind the others, for depth. */
  back: boolean
}

export interface DecorOlive {
  x: number
  y: number
  angle: number
}

export interface OliveDecor {
  /** A point inside the cards' box: the decor node sits here, so fit-to-view ignores the foliage's reach. */
  origin: Point
  /** Area the decor is drawn in, flow coordinates. */
  bounds: Rect
  /** Nothing is drawn below this y: the lower trunk stays bare. */
  bareBelow: number
  /** The routed wood the twigs grew from (polylines), as the edges draw it. */
  wood: Point[][]
  twigs: DecorTwig[]
  shoots: Shoot[]
  /** Soft clumps behind the shoots, as one path. */
  blobs: string
  /** Stalks of all olive clusters, as one path. */
  stems: string
  olives: DecorOlive[]
}

const f = (n: number) => n.toFixed(1)
const r1 = (n: number) => Math.round(n * 10) / 10

/**
 * A shoot, drawn once and reused: a stem growing along +x that droops toward +y, with opposite
 * pairs of narrow leaves that open wide at the base and close toward the tip. Two-tone: each leaf
 * is split along its midrib into a darker top half and a lighter underside.
 */
function shootPaths(pairs: number): { length: number; stem: string; top: string; under: string } {
  const length = 14 + pairs * 4
  const droop = 0.38
  const stem = (u: number) => {
    const k = u / length
    return { x: u, y: length * droop * 0.22 * k * k, a: droop * k }
  }
  let top = ''
  let under = ''
  const leaf = (at: { x: number; y: number }, angle: number, size: number) => {
    const cos = Math.cos(angle)
    const sin = Math.sin(angle)
    const w = size * 0.21
    const p = (u: number, v: number) => `${f(at.x + u * cos - v * sin)} ${f(at.y + u * sin + v * cos)}`
    top += `M${p(0, 0)}C${p(size * 0.25, -w)} ${p(size * 0.7, -w)} ${p(size, 0)}Z`
    under += `M${p(0, 0)}C${p(size * 0.25, w)} ${p(size * 0.7, w)} ${p(size, 0)}Z`
  }
  for (let k = 0; k < pairs; k++) {
    const s = stem(length * (0.2 + (0.65 * k) / Math.max(1, pairs - 1)))
    const open = (55 - 22 * (k / pairs)) * DEG
    const size = 13.5 + Math.sin((k / pairs) * Math.PI) * 2.5
    leaf(s, s.a - open, size)
    leaf(s, s.a + open, size)
  }
  const end = stem(length)
  leaf(end, end.a, 14)
  const pts = Array.from({ length: 9 }, (_, i) => stem((length * i) / 8))
  return { length, stem: `M${pts.map((p) => `${f(p.x)} ${f(p.y)}`).join('L')}`, top, under }
}

export const SHOOT_VARIANTS = [3, 4, 5].map(shootPaths)

function hashSeed(seed: string): number {
  let h = 2166136261
  for (let i = 0; i < seed.length; i++) h = Math.imul(h ^ seed.charCodeAt(i), 16777619)
  return h >>> 0
}

/** Small seeded generator (mulberry32): the same seed always gives the same sequence. */
function seeded(seed: string): () => number {
  let a = hashSeed(seed)
  return () => {
    a = (a + 0x6d2b79f5) | 0
    let t = Math.imul(a ^ (a >>> 15), 1 | a)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

const inside = (cards: Rect[], x: number, y: number, pad: number) =>
  cards.some((c) => x > c.x - pad && x < c.x + c.width + pad && y > c.y - pad && y < c.y + c.height + pad)

/** A fine twig: a quadratic from (ox, oy) heading (dx, dy), arched a little so its end droops. */
interface Twig {
  ox: number
  oy: number
  dx: number
  dy: number
  len: number
  bend: number
  width: number
  leader: boolean
  priority: number
}

function twigControl(t: Twig) {
  const ex = t.ox + t.dx * t.len
  const ey = t.oy + t.dy * t.len
  return { ex, ey, cx: (t.ox + ex) / 2, cy: (t.oy + ey) / 2 - t.bend }
}

function twigPoint(t: Twig, u: number): Point {
  const { ex, ey, cx, cy } = twigControl(t)
  const v = 1 - u
  return { x: v * v * t.ox + 2 * v * u * cx + u * u * ex, y: v * v * t.oy + 2 * v * u * cy + u * u * ey }
}

function twigTangent(t: Twig, u: number): Point {
  const { ex, ey, cx, cy } = twigControl(t)
  const x = 2 * (1 - u) * (cx - t.ox) + 2 * u * (ex - cx)
  const y = 2 * (1 - u) * (cy - t.oy) + 2 * u * (ey - cy)
  const n = Math.hypot(x, y) || 1
  return { x: x / n, y: y / n }
}

/** A wood curve as a polyline with cumulative lengths, to walk along it. */
function walkable(curve: Point[]) {
  const pts: Point[] = []
  const cum: number[] = [0]
  for (let i = 0; i <= 24; i++) {
    pts.push(sampleCurve(curve, i / 24).point)
    if (i > 0) cum.push(cum[i - 1] + Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y))
  }
  const at = (s: number): Point => {
    let i = 1
    while (i < cum.length - 1 && cum[i] < s) i++
    const k = Math.min(1, Math.max(0, (s - cum[i - 1]) / (cum[i] - cum[i - 1] || 1)))
    return { x: pts[i - 1].x + (pts[i].x - pts[i - 1].x) * k, y: pts[i - 1].y + (pts[i].y - pts[i - 1].y) * k }
  }
  return { pts, length: cum[cum.length - 1], at }
}

interface Candidate extends Shoot {
  priority: number
  reach: number
  dirX: number
  dirY: number
}

/**
 * Foliage for the olive view, grown from the finished layout's real wood: fine twigs leave the
 * routed trunk and branches (and the top step), and every leaf shoot sits on a twig, so nothing
 * floats. Leaves hang as paired shoots that point along their twig and droop; a darker layer of soft
 * clumps behind gives mass. Pure: `seed` (roadmap id plus node ids) fixes every choice. Keeps off the
 * cards, and leaves the lower trunk bare.
 */
export function oliveDecor(layout: OliveLayout, edges: DecorEdge[], seed: string): OliveDecor {
  const empty: OliveDecor = {
    origin: { x: 0, y: 0 },
    bounds: { x: 0, y: 0, width: 0, height: 0 },
    bareBelow: 0,
    wood: [],
    twigs: [],
    shoots: [],
    blobs: '',
    stems: '',
    olives: [],
  }
  const ids = [...layout.positions.keys()].sort()
  const cardOf = (id: string): Rect => {
    const p = layout.positions.get(id) as Point
    return { x: p.x, y: p.y, width: layout.role.get(id) === 'side' ? OLIVE_SIDE_WIDTH : OLIVE_CARD_WIDTH, height: layout.heights.get(id) ?? 0 }
  }
  const cards = ids.map(cardOf)
  if (cards.length === 0) return empty

  const minX = Math.min(...cards.map((c) => c.x))
  const maxX = Math.max(...cards.map((c) => c.x + c.width))
  const minY = Math.min(...cards.map((c) => c.y))
  const maxY = Math.max(...cards.map((c) => c.y + c.height))
  const root = layout.rootId ? cardOf(layout.rootId) : null
  const bareBelow = Math.min(minY + (maxY - minY) * (1 - BARE_FRACTION), root ? root.y + root.height / 2 : Infinity)
  const midX = (minX + maxX) / 2
  const rand = seeded(seed)

  // The wood: every routed trunk stretch, twig and sub twig, bottom to top.
  const woods = edges
    .filter((e) => ['trunk', 'twig', 'subtwig'].includes(e.data.kind) && layout.positions.has(e.source) && layout.positions.has(e.target))
    .map((e) => ({ ...e, ...woodCurve(e.data, cardOf(e.source), cardOf(e.target)) }))
    .sort((a, b) => b.curve[0].y - a.curve[0].y || (a.source + a.target < b.source + b.target ? -1 : 1))
    .map((w) => ({ ...w, walk: walkable(w.curve) }))

  const twigs: Twig[] = []
  /** Grows a twig from (ox, oy) heading `dir`, cut short where it meets a card or the bare trunk. */
  const grow = (ox: number, oy: number, dir: Point, minLen: number, maxLen: number, width: number, leader: boolean) => {
    const len = minLen + rand() * (maxLen - minLen)
    const bend = 4 + rand() * 9
    const priority = (leader ? 2 : 0) + rand()
    if (inside(cards, ox, oy, 0) || oy >= bareBelow) return
    const twig: Twig = { ox, oy, dx: dir.x, dy: dir.y, len, bend, width, leader, priority }
    let clear = 0
    for (let k = 1; k <= 8; k++) {
      const p = twigPoint(twig, k / 8)
      if (inside(cards, p.x, p.y, 4) || p.y >= bareBelow) break
      clear = k / 8
    }
    if (len * clear < MIN_TWIG) return
    twig.len = len * clear
    twigs.push(twig)
  }
  /** Heading `angle` degrees off straight up, toward `side`. */
  const heading = (angle: number, side: 1 | -1): Point => ({ x: side * Math.sin(angle * DEG), y: -Math.cos(angle * DEG) })

  let side: 1 | -1 = rand() < 0.5 ? 1 : -1
  for (const wood of woods) {
    const { length } = wood.walk
    if (wood.data.kind === 'trunk') {
      // Along the spine every TWIG_SPACING, alternating sides, out almost level so they run along the gap.
      for (let s = Math.max(6, length * 0.1); s <= length * 0.85; s += TWIG_SPACING) {
        const p = wood.walk.at(s)
        if (rand() > 0.06) grow(p.x, p.y, heading(62 + rand() * 23, side), 40, 120, 1.2 + rand() * 0.6, false)
        side = side === 1 ? -1 : 1
        if (rand() < 0.4) grow(p.x, p.y, heading(62 + rand() * 23, side), 40, 100, 1.2 + rand() * 0.6, false)
      }
    } else {
      // Out from the middle of a side twig, up and away from the trunk.
      const p = wood.walk.at(length * 0.5)
      if (rand() < 0.7) grow(p.x, p.y, heading(35 + rand() * 30, wood.data.side === 'left' ? -1 : 1), 30, 70, 1.2 + rand() * 0.5, false)
    }
  }

  // The top step grows leaders up and out from behind its top edge, which caps the crown.
  const trunkEdges = edges.filter((e) => e.data.kind === 'trunk')
  const parents = new Set(trunkEdges.map((e) => e.source))
  const children = new Set(trunkEdges.map((e) => e.target))
  for (const id of ids) {
    if (layout.role.get(id) !== 'trunk' || parents.has(id) || !children.has(id)) continue
    const card = cardOf(id)
    for (const [dx, angle] of [[-24, -42], [0, 0], [24, 42]]) {
      const a = angle + (rand() - 0.5) * 16
      grow(card.x + card.width / 2 + dx, card.y - 0.5, heading(Math.abs(a), a < 0 ? -1 : 1), 40, 70, 2.2, true)
    }
  }

  // Thin to the cap, dropping the lowest priority first (leaders are kept), then back to top.
  const kept = [...twigs].sort((a, b) => b.priority - a.priority).slice(0, MAX_TWIGS).sort((a, b) => a.oy - b.oy || a.ox - b.ox)

  // Shoots: one at each twig's tip, growing on from it, and a few along its sides.
  const candidates: Candidate[] = []
  const shootAt = (twig: Twig, u: number, offset: number, odds: number) => {
    const origin = twigPoint(twig, u)
    const tangent = twigTangent(twig, u)
    const angle = Math.atan2(tangent.y, tangent.x) + offset
    const variant = Math.floor(rand() * SHOOT_VARIANTS.length)
    const scale = 0.9 + rand() * 0.2
    const back = rand() < 0.5
    const priority = rand()
    if (rand() > odds) return
    const dirX = Math.cos(angle)
    const dirY = Math.sin(angle)
    const reach = SHOOT_VARIANTS[variant].length * scale
    const mid = { x: origin.x + dirX * reach * 0.5, y: origin.y + dirY * reach * 0.5 }
    const tip = { x: origin.x + dirX * reach, y: origin.y + dirY * reach }
    if (tip.y >= bareBelow || inside(cards, tip.x, tip.y, 3) || inside(cards, mid.x, mid.y, 3)) return
    candidates.push({
      x: r1(origin.x),
      y: r1(origin.y),
      rotate: r1(angle / DEG),
      scale: r1(scale),
      // The local +y side is the droop: it points down once rotated only when the shoot heads right.
      flip: dirX >= 0 ? 1 : -1,
      variant,
      back,
      priority,
      reach,
      dirX,
      dirY,
    })
  }
  for (const twig of kept) {
    // Fewer shoots toward the outer edge of the crown, so it thins there.
    const outer = Math.min(1, Math.abs(twigPoint(twig, 1).x - midX) / 260)
    const odds = 0.92 - 0.35 * outer
    shootAt(twig, 1, 0, odds)
    const extra = Math.min(4, Math.floor(twig.len / 18))
    let sign: 1 | -1 = rand() < 0.5 ? 1 : -1
    for (let k = 0; k < extra; k++) {
      shootAt(twig, 0.3 + (0.6 * k) / Math.max(1, extra - 1), sign * (38 + rand() * 22) * DEG, odds * 0.85)
      sign = sign === 1 ? -1 : 1
    }
  }
  const shoots = [...candidates].sort((a, b) => b.priority - a.priority).slice(0, MAX_SHOOTS).sort((a, b) => a.y - b.y || a.x - b.x)

  // Back layer: soft clumps hugging the twigs, one by the tip and one part-way along.
  const circles: { x: number; y: number; r: number }[] = []
  for (const twig of kept.slice(0, MAX_BLOBS / 2)) {
    for (const u of [0.62, 1]) {
      const p = twigPoint(twig, u)
      const r = 9 + rand() * 8
      if (!inside(cards, p.x, p.y, 0)) circles.push({ x: p.x, y: p.y + 4, r })
    }
  }
  const blobs = circles
    .map(({ x, y, r }) => `M${f(x - r)} ${f(y)}a${f(r)} ${f(r)} 0 1 0 ${f(2 * r)} 0a${f(r)} ${f(r)} 0 1 0 ${f(-2 * r)} 0Z`)
    .join('')

  // Olives hang from the stem of a few shoots, never on a card or the bare trunk.
  const stems: string[] = []
  const olives: DecorOlive[] = []
  let clusters = 0
  const odds = Math.min(1 / 6, (MAX_OLIVE_CLUSTERS * 1.5) / Math.max(1, shoots.length))
  for (const shoot of shoots) {
    const pick = rand()
    const triple = rand() < 0.4
    if (clusters >= MAX_OLIVE_CLUSTERS || pick >= odds) continue
    const base = { x: shoot.x + shoot.dirX * shoot.reach * 0.5, y: shoot.y + shoot.dirY * shoot.reach * 0.5 + 2 }
    const count = triple ? 3 : 2
    const placed: DecorOlive[] = []
    for (let i = 0; i < count; i++) {
      const dx = (i - (count - 1) / 2) * 8
      const end = { x: base.x + dx, y: base.y + 9 + (i % 2) * 3 }
      const fruit = { x: end.x + dx * 0.12, y: end.y + 5 }
      if (inside(cards, fruit.x, fruit.y, 2) || inside(cards, base.x, base.y, 0) || fruit.y >= bareBelow) continue
      stems.push(`M${f(base.x)} ${f(base.y)}L${f(end.x)} ${f(end.y)}`)
      placed.push({ x: r1(fruit.x), y: r1(fruit.y), angle: r1(dx * 2.5) })
    }
    if (placed.length > 0) {
      olives.push(...placed)
      clusters++
    }
  }

  const finalTwigs: DecorTwig[] = kept.map((t) => {
    const path = Array.from({ length: 13 }, (_, i) => twigPoint(t, i / 12)).map((p) => ({ x: r1(p.x), y: r1(p.y) }))
    const { cx, cy } = twigControl(t)
    return { d: `M${path[0].x} ${path[0].y}Q${r1(cx)} ${r1(cy)} ${path[12].x} ${path[12].y}`, width: r1(t.width), leader: t.leader, path }
  })

  const xs = [...finalTwigs.flatMap((t) => t.path.map((p) => p.x)), ...shoots.flatMap((s) => [s.x - 34, s.x + 34]), ...circles.flatMap((c) => [c.x - c.r, c.x + c.r])]
  const ys = [...finalTwigs.flatMap((t) => t.path.map((p) => p.y)), ...shoots.flatMap((s) => [s.y - 34, s.y + 34]), ...circles.flatMap((c) => [c.y - c.r, c.y + c.r])]
  if (xs.length === 0) return { ...empty, bareBelow: r1(bareBelow) }
  const bx = Math.min(...xs) - 6
  const by = Math.min(...ys) - 6

  return {
    origin: { x: r1(midX), y: r1((minY + maxY) / 2) },
    bounds: { x: r1(bx), y: r1(by), width: r1(Math.max(...xs) + 6 - bx), height: r1(Math.max(...ys) + 6 - by) },
    bareBelow: r1(bareBelow),
    wood: woods.map((w) => w.walk.pts.map((p) => ({ x: r1(p.x), y: r1(p.y) }))),
    twigs: finalTwigs,
    shoots: shoots.map(({ x, y, rotate, scale, flip, variant, back }) => ({ x, y, rotate, scale, flip, variant, back })),
    blobs,
    stems: stems.join(''),
    olives,
  }
}
