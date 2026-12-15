export interface Point {
  x: number
  y: number
}

/** The trunk starts thick at the main topic and thins slowly, so a long spine never turns into a twig. */
export function trunkWidth(rank: number): number {
  return Math.max(5, 12 * 0.94 ** Math.max(0, rank))
}

const SAMPLES = 20
const MAX_BEND = 96

/** A point and unit direction on the cubic Bézier p0..p3 at t. */
function sample([p0, p1, p2, p3]: Point[], t: number): { point: Point; tangent: Point } {
  const u = 1 - t
  const point = {
    x: u * u * u * p0.x + 3 * u * u * t * p1.x + 3 * u * t * t * p2.x + t * t * t * p3.x,
    y: u * u * u * p0.y + 3 * u * u * t * p1.y + 3 * u * t * t * p2.y + t * t * t * p3.y,
  }
  let dx = 3 * u * u * (p1.x - p0.x) + 6 * u * t * (p2.x - p1.x) + 3 * t * t * (p3.x - p2.x)
  let dy = 3 * u * u * (p1.y - p0.y) + 6 * u * t * (p2.y - p1.y) + 3 * t * t * (p3.y - p2.y)
  const length = Math.hypot(dx, dy)
  if (length === 0) {
    dx = p3.x - p0.x
    dy = p3.y - p0.y
  }
  const norm = Math.hypot(dx, dy) || 1
  return { point, tangent: { x: dx / norm, y: dy / norm } }
}

/** Control points of a branch growing vertically out of one card and into the next. */
export function branchCurve(from: Point, to: Point): Point[] {
  // Capped, so a branch across several ranks hugs a straighter line instead of sweeping out sideways.
  const dy = to.y - from.y
  const bend = Math.sign(dy) * Math.min(Math.abs(dy) * 0.55, MAX_BEND)
  return [from, { x: from.x, y: from.y + bend }, { x: to.x, y: to.y - bend }, to]
}

/** Control points of a twig running sideways from a card to a note. */
export function twigCurve(from: Point, to: Point): Point[] {
  const bend = (to.x - from.x) * 0.5
  return [from, { x: from.x + bend, y: from.y }, { x: to.x - bend, y: to.y }, to]
}

/** A closed outline around the curve, `startWidth` wide at its start and `endWidth` at its end. */
export function taperedOutline(curve: Point[], startWidth: number, endWidth: number): string {
  const left: Point[] = []
  const right: Point[] = []
  for (let i = 0; i <= SAMPLES; i++) {
    const t = i / SAMPLES
    const { point, tangent } = sample(curve, t)
    const half = (startWidth + (endWidth - startWidth) * t) / 2
    left.push({ x: point.x - tangent.y * half, y: point.y + tangent.x * half })
    right.push({ x: point.x + tangent.y * half, y: point.y - tangent.x * half })
  }
  const fmt = (p: Point) => `${p.x.toFixed(1)} ${p.y.toFixed(1)}`
  return `M${left.map(fmt).join(' L')} L${right.reverse().map(fmt).join(' L')} Z`
}

/** A box leaves and olives keep out of: a card, in flow coordinates. */
export interface Obstacle {
  x: number
  y: number
  width: number
  height: number
}

const OBSTACLE_PAD = 6
const hits = (obstacles: Obstacle[], x: number, y: number) =>
  obstacles.some(
    (o) => x > o.x - OBSTACLE_PAD && x < o.x + o.width + OBSTACLE_PAD && y > o.y - OBSTACLE_PAD && y < o.y + o.height + OBSTACLE_PAD,
  )

/** Small repeatable pseudo-random number in [0, 1) from a string and an index, so leaves never jump between renders. */
function jitter(seed: string, index: number): number {
  let h = 2166136261 ^ index
  for (let i = 0; i < seed.length; i++) h = Math.imul(h ^ seed.charCodeAt(i), 16777619)
  return ((h >>> 0) % 1000) / 1000
}

const fmt = (n: number) => n.toFixed(1)

/** One narrow, pointed leaf from (x, y) in direction `angle` (degrees), as path data. */
function leafPath(x: number, y: number, angle: number, length: number, width: number): string {
  const rad = (angle * Math.PI) / 180
  const cos = Math.cos(rad)
  const sin = Math.sin(rad)
  const at = (u: number, v: number) => `${fmt(x + u * cos - v * sin)} ${fmt(y + u * sin + v * cos)}`
  return `M${at(0, 0)}C${at(length * 0.25, -width)} ${at(length * 0.7, -width)} ${at(length, 0)}C${at(length * 0.7, width)} ${at(length * 0.25, width)} ${at(0, 0)}Z`
}

/** Leaf outline for one leaf, unless it would reach into a card. */
function freeLeaf(obstacles: Obstacle[], x: number, y: number, angle: number, length: number, width: number): string {
  const rad = (angle * Math.PI) / 180
  const clear = [0, 0.5, 1].every((k) => !hits(obstacles, x + Math.cos(rad) * length * k, y + Math.sin(rad) * length * k))
  return clear ? leafPath(x, y, angle, length, width) : ''
}

/** Two small leaves off the side of a trunk stretch, pointing up and out. Leaves that would touch a card are left out. */
export function sideSprig(curve: Point[], side: 'left' | 'right', seed: string, obstacles: Obstacle[]): string {
  const { point, tangent } = sample(curve, 0.5)
  const heading = (Math.atan2(tangent.y, tangent.x) * 180) / Math.PI
  const turn = side === 'right' ? 1 : -1
  // From the bark's edge, not its middle.
  const x = point.x - turn * tangent.y * 4
  const y = point.y + turn * tangent.x * 4
  return [72, 44]
    .map((angle, index) => freeLeaf(obstacles, x, y, heading + turn * angle, 17 + jitter(seed, index) * 3, 3))
    .join('')
}

/** A small fan of three leaves at the end of a branch, angled away from the card it meets. */
export function leafCluster(curve: Point[], seed: string, obstacles: Obstacle[], t = 0.88): string {
  const { point, tangent } = sample(curve, t)
  const heading = (Math.atan2(tangent.y, tangent.x) * 180) / Math.PI
  return [-62, 0, 62]
    .map((turn, index) => freeLeaf(obstacles, point.x, point.y, heading + turn, 16 + jitter(seed, index + 7) * 3, 3))
    .join('')
}

/** Two olives on short stems hanging from a curve at t. Empty if they would touch a card. */
export function olivePair(curve: Point[], t: number, obstacles: Obstacle[]): { stems: string; olives: { x: number; y: number; angle: number }[] } {
  const { point } = sample(curve, t)
  const stems: string[] = []
  const olives: { x: number; y: number; angle: number }[] = []
  for (const side of [-1, 1]) {
    const base = { x: point.x + side * 2, y: point.y + 1 }
    const end = { x: base.x + side * 5, y: base.y + 8 }
    const center = { x: end.x + side * 1.5, y: end.y + 5 }
    if (hits(obstacles, center.x, center.y) || hits(obstacles, base.x, base.y)) continue
    stems.push(`M${fmt(base.x)} ${fmt(base.y)}L${fmt(end.x)} ${fmt(end.y)}`)
    olives.push({ ...center, angle: side * -15 })
  }
  return { stems: stems.join(''), olives }
}
