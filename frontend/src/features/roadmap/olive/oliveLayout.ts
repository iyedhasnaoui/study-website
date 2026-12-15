import type { RoadmapNodeType } from '../types'

/** Sizes shared by the layout, the node card and the trunk drawing (px, flow coordinates). */
export const OLIVE_CARD_WIDTH = 160
/** Cards hanging beside the trunk on a twig. */
export const OLIVE_SIDE_WIDTH = 120
/** Horizontal length of a twig between a trunk card and the side cards. */
export const OLIVE_TWIG = 28
/** Visible trunk between the reserved space of two steps. */
export const OLIVE_TRUNK_GAP = 56
const STACK_GAP = 12
const STRAND_GAP = 32
/** How far a lone step leans off the centre line when the trunk sways (cycled by rank). */
const SWAY = [40, 44, 48]

export type OliveRole = 'trunk' | 'side' | 'spare'
export type OliveSide = 'left' | 'right'
export type OliveEdgeKind = 'trunk' | 'twig' | 'subtwig' | 'link'

export interface OliveCardText {
  title: string
  description: string | null
  gate: boolean
  hasLink: boolean
}

export interface OliveInputNode {
  id: string
  nodeType: RoadmapNodeType
  /** The author's stored x: keeps their left/right intent among siblings. */
  positionX: number
  /** Used to estimate the card's height; a default per type when left out. */
  text?: OliveCardText
}

export interface OliveInputEdge {
  source: string
  target: string
}

export interface OliveSideItem {
  /** The trunk step this item hangs beside. */
  anchor: string
  /** The trunk step for the first item of a twig, else the side item above it in the column. */
  parent: string
  side: OliveSide
  /** 0 for an item on a twig from the trunk, 1+ for its own children below it. */
  depth: number
  /** Place among the twigs leaving the same side of the anchor, top to bottom (depth 0 only). */
  index: number
  count: number
}

export interface OliveLayout {
  /** Top-left corner of each card. */
  positions: Map<string, { x: number; y: number }>
  /** Estimated card heights the layout reserved room for. */
  heights: Map<string, number>
  /** Trunk steps: distance from the main topic along the longest path. Side items take their anchor's rank. */
  rank: Map<string, number>
  role: Map<string, OliveRole>
  sideItems: Map<string, OliveSideItem>
  /** How each edge is drawn, keyed by `oliveEdgeKey`. */
  edgeKind: Map<string, OliveEdgeKind>
  /** Trunk steps that two or more trunk strands grow into. */
  merges: Set<string>
  /** The main topic's id, or null when the graph has none. */
  rootId: string | null
}

export const oliveEdgeKey = (source: string, target: string) => `${source}\u0000${target}`

/** Lines `text` takes when wrapped at `perLine` characters (word by word, long words split). */
function wrappedLines(text: string, perLine: number): number {
  let lines = 1
  let used = 0
  for (const word of text.trim().split(/\s+/)) {
    let length = word.length
    if (used > 0 && used + 1 + length <= perLine) {
      used += 1 + length
      continue
    }
    if (used > 0) lines++
    while (length > perLine) {
      lines++
      length -= perLine
    }
    used = length
  }
  return lines
}

/**
 * Upper estimate of a card's rendered height (px) from its text, matching `OliveNode`'s classes:
 * title clamped to 3 lines, subtitle to 2. Errs on the tall side so reserved room is never short.
 */
export function estimateCardHeight(nodeType: RoadmapNodeType, text: OliveCardText | undefined, width: number): number {
  const isNote = nodeType === 'NOTE'
  const isSub = nodeType === 'SECONDARY'
  const minHeight = isSub ? 40 : isNote ? 40 : 48
  if (!text) return minHeight + (isNote || isSub ? 4 : 16)

  const inner = width - 24 - 4 - (isNote ? 18 : 0)
  const fontSize = isNote ? 12 : isSub ? 13 : 14
  const titleLines = Math.min(3, wrappedLines(text.title || ' ', Math.floor(inner / (fontSize * 0.6))))
  let height = 4 + (isSub ? 12 : 16) + titleLines * Math.ceil(fontSize * 1.375)
  if (text.description?.trim() && !isNote) {
    height += 2 + Math.min(2, wrappedLines(text.description, Math.floor(inner / (11 * 0.55)))) * 16
  }
  if (text.gate) height += 22
  if (text.hasLink) height += 19
  return Math.max(minHeight, height) + 4
}

/**
 * Lays a roadmap out as a vertical spine growing upward from the main topic: core steps, and
 * anything on a path between two of them, form the trunk; everything else hangs beside the trunk
 * step it grows from on a short twig. Stored positions only decide left/right order. Pure; at
 * most 25 nodes, so cost is negligible.
 */
export function oliveLayout(nodes: OliveInputNode[], edges: OliveInputEdge[]): OliveLayout {
  const byId = new Map(nodes.map((node) => [node.id, node]))
  const outgoing = new Map<string, string[]>()
  const incoming = new Map<string, string[]>()
  const seen = new Set<string>()
  for (const { source, target } of edges) {
    const key = oliveEdgeKey(source, target)
    if (seen.has(key) || source === target || !byId.has(source) || !byId.has(target)) continue
    seen.add(key)
    outgoing.set(source, [...(outgoing.get(source) ?? []), target])
    incoming.set(target, [...(incoming.get(target) ?? []), source])
  }
  const xOf = (id: string) => (byId.get(id) as OliveInputNode).positionX
  const byX = (a: string, b: string) => xOf(a) - xOf(b) || (a < b ? -1 : a > b ? 1 : 0)

  const root = nodes.find((node) => node.nodeType === 'ROOT') ?? null
  const role = new Map<string, OliveRole>()
  const rank = new Map<string, number>()
  const sideItems = new Map<string, OliveSideItem>()
  /** Each trunk step's side columns, top to bottom. */
  const columns = new Map<string, Record<OliveSide, string[]>>()

  if (root) {
    // Everything the main topic reaches (breadth first, so a draft's loops can't hang it).
    const reachable = new Set([root.id])
    const queue = [root.id]
    while (queue.length > 0) {
      for (const next of outgoing.get(queue.shift() as string) ?? []) {
        if (!reachable.has(next)) {
          reachable.add(next)
          queue.push(next)
        }
      }
    }

    // Trunk: whatever still leads to a core step. Every reachable node descends from the main
    // topic, so this is exactly "on a path between two trunk steps", whatever its type.
    const trunk = new Set<string>()
    const back = [...reachable].filter((id) => ['ROOT', 'PRIMARY'].includes((byId.get(id) as OliveInputNode).nodeType))
    back.forEach((id) => trunk.add(id))
    while (back.length > 0) {
      for (const previous of incoming.get(back.shift() as string) ?? []) {
        if (reachable.has(previous) && !trunk.has(previous)) {
          trunk.add(previous)
          back.push(previous)
        }
      }
    }

    // Longest path over trunk edges (Kahn); steps on a loop never settle and go to the spare row.
    const trunkChildren = (id: string) => (outgoing.get(id) ?? []).filter((next) => trunk.has(next))
    const inDegree = new Map<string, number>()
    for (const id of trunk) inDegree.set(id, (incoming.get(id) ?? []).filter((previous) => trunk.has(previous)).length)
    const ready = [...trunk].filter((id) => inDegree.get(id) === 0)
    for (const id of ready) rank.set(id, 0)
    while (ready.length > 0) {
      const id = ready.shift() as string
      for (const next of trunkChildren(id)) {
        rank.set(next, Math.max(rank.get(next) ?? 0, (rank.get(id) as number) + 1))
        const remaining = (inDegree.get(next) as number) - 1
        inDegree.set(next, remaining)
        if (remaining === 0) ready.push(next)
      }
    }
    for (const [id, degree] of inDegree) {
      if (degree > 0) rank.delete(id)
      else role.set(id, 'trunk')
    }

    // Side items: the first of a twig hangs on its lowest trunk parent; its own children follow it.
    const anchorOf = new Map<string, string>()
    for (const id of reachable) {
      const parents = (incoming.get(id) ?? []).filter((previous) => role.get(previous) === 'trunk')
      if (trunk.has(id) || parents.length === 0) continue
      anchorOf.set(id, parents.reduce((low, parent) => ((rank.get(parent) as number) < (rank.get(low) as number) ? parent : low)))
    }
    const tops = [...anchorOf.keys()]
    const parentOf = new Map(anchorOf)
    const children = new Map<string, string[]>()
    const anchorRank = (id: string) => rank.get(anchorOf.get(id) as string) as number
    const walk = [...tops].sort((a, b) => anchorRank(a) - anchorRank(b) || byX(a, b))
    const assigned = new Set(walk)
    for (let i = 0; i < walk.length; i++) {
      for (const next of [...(outgoing.get(walk[i]) ?? [])].sort(byX)) {
        if (trunk.has(next) || assigned.has(next)) continue
        assigned.add(next)
        parentOf.set(next, walk[i])
        children.set(walk[i], [...(children.get(walk[i]) ?? []), next])
        walk.push(next)
      }
    }

    // Blocks (an item and everything below it in its column) go to the lighter side, so the trunk
    // stays balanced. Ties alternate, starting on the side the author drew the first one.
    const block = (id: string): string[] => [id, ...(children.get(id) ?? []).flatMap(block)]
    const sideHeight = (id: string) => {
      const node = byId.get(id) as OliveInputNode
      return estimateCardHeight(node.nodeType, node.text, OLIVE_SIDE_WIDTH) + STACK_GAP
    }
    const byAnchor = new Map<string, string[]>()
    for (const id of tops) byAnchor.set(anchorOf.get(id) as string, [...(byAnchor.get(anchorOf.get(id) as string) ?? []), id])
    for (const [anchor, items] of byAnchor) {
      items.sort(byX)
      const load = { left: 0, right: 0 }
      const onSide: Record<OliveSide, string[]> = { left: [], right: [] }
      let last: OliveSide = xOf(items[0]) >= xOf(anchor) ? 'left' : 'right'
      for (const id of items) {
        const side: OliveSide = load.left === load.right ? (last === 'left' ? 'right' : 'left') : load.left < load.right ? 'left' : 'right'
        load[side] += block(id).reduce((sum, member) => sum + sideHeight(member), 0)
        onSide[side].push(id)
        last = side
      }
      const sides: Record<OliveSide, string[]> = { left: [], right: [] }
      for (const side of ['left', 'right'] as const) {
        onSide[side].forEach((id, index) => {
          for (const member of block(id)) {
            const parent = parentOf.get(member) as string
            const depth = member === id ? 0 : (sideItems.get(parent) as OliveSideItem).depth + 1
            const count = onSide[side].length
            sideItems.set(member, { anchor, parent, side, depth, index: depth === 0 ? index : 0, count: depth === 0 ? count : 0 })
            role.set(member, 'side')
            rank.set(member, rank.get(anchor) as number)
            sides[side].push(member)
          }
        })
      }
      columns.set(anchor, sides)
    }
  }
  for (const node of nodes) if (!role.has(node.id)) role.set(node.id, 'spare')

  const heights = new Map(
    nodes.map((node) => [
      node.id,
      estimateCardHeight(node.nodeType, node.text, role.get(node.id) === 'side' ? OLIVE_SIDE_WIDTH : OLIVE_CARD_WIDTH),
    ]),
  )
  const height = (id: string) => heights.get(id) as number

  const stackHeight = (ids: string[]) => ids.reduce((sum, id) => sum + height(id), 0) + Math.max(0, ids.length - 1) * STACK_GAP

  const trunkIds = nodes.filter((node) => role.get(node.id) === 'trunk').map((node) => node.id)
  const trunkParents = (id: string) => (incoming.get(id) ?? []).filter((previous) => role.get(previous) === 'trunk')
  const trunkKids = (id: string) => (outgoing.get(id) ?? []).filter((next) => role.get(next) === 'trunk')
  const merges = new Set(trunkIds.filter((id) => trunkParents(id).length > 1))

  // Horizontal room on each side of a trunk card's centre, side columns included. A strand
  // (a chain of single-parent, single-child steps) takes its widest member's room, so it stays straight.
  const ownExtent = (id: string) => {
    const sides = columns.get(id)
    const half = OLIVE_CARD_WIDTH / 2
    const reach = OLIVE_TWIG + OLIVE_SIDE_WIDTH
    return { left: half + (sides?.left.length ? reach : 0), right: half + (sides?.right.length ? reach : 0) }
  }
  const strandOf = new Map<string, string>()
  for (const id of [...trunkIds].sort((a, b) => (rank.get(a) as number) - (rank.get(b) as number))) {
    const parents = trunkParents(id)
    const joins = parents.length === 1 && trunkKids(parents[0]).length === 1
    strandOf.set(id, joins ? (strandOf.get(parents[0]) as string) : id)
  }
  const strandExtent = new Map<string, { left: number; right: number }>()
  for (const id of trunkIds) {
    const key = strandOf.get(id) as string
    const own = ownExtent(id)
    const wide = strandExtent.get(key) ?? { left: 0, right: 0 }
    strandExtent.set(key, { left: Math.max(wide.left, own.left), right: Math.max(wide.right, own.right) })
  }
  const extent = (id: string) => strandExtent.get(strandOf.get(id) as string) as { left: number; right: number }

  const rows = new Map<number, string[]>()
  for (const id of trunkIds) rows.set(rank.get(id) as number, [...(rows.get(rank.get(id) as number) ?? []), id])
  const rankList = [...rows.keys()].sort((a, b) => a - b)

  // Rows bottom to top: siblings that share parents form a group centred over them, packed by
  // their room; a left-to-right sweep then removes overlaps between groups.
  const centerX = new Map<string, number>()
  for (const r of rankList) {
    const groups = new Map<string, { want: number; ids: string[] }>()
    for (const id of rows.get(r) as string[]) {
      const parents = trunkParents(id).filter((parent) => centerX.has(parent)).sort()
      const want = parents.length > 0 ? parents.reduce((sum, parent) => sum + (centerX.get(parent) as number), 0) / parents.length : 0
      const key = parents.length > 0 ? parents.join('\u0000') : `\u0001${id}`
      const group = groups.get(key) ?? { want, ids: [] }
      group.ids.push(id)
      groups.set(key, group)
    }
    const items: { id: string; want: number }[] = []
    const sorted = [...groups.values()].map((group) => ({ ...group, ids: group.ids.sort(byX) })).sort((a, b) => a.want - b.want || byX(a.ids[0], b.ids[0]))
    for (const { want, ids } of sorted) {
      const offsets = [0]
      for (let i = 1; i < ids.length; i++) offsets.push(offsets[i - 1] + extent(ids[i - 1]).right + STRAND_GAP + extent(ids[i]).left)
      const shift = want - (offsets[0] + offsets[offsets.length - 1]) / 2
      ids.forEach((id, i) => items.push({ id, want: offsets[i] + shift }))
    }
    const placed: number[] = []
    items.forEach((item, i) => {
      const min = i === 0 ? -Infinity : placed[i - 1] + extent(items[i - 1].id).right + STRAND_GAP + extent(item.id).left
      placed.push(Math.max(item.want, min))
    })
    const drift = items.length > 0 && r > 0 ? items.reduce((sum, item, i) => sum + placed[i] - item.want, 0) / items.length : 0
    items.forEach((item, i) => centerX.set(item.id, placed[i] - drift))
  }

  // Without side items the trunk sways: a lone step leans left and right in turn. Deterministic.
  if (sideItems.size === 0) {
    for (const r of rankList) {
      const row = rows.get(r) as string[]
      if (r === 0 || row.length !== 1) continue
      centerX.set(row[0], (centerX.get(row[0]) as number) + (r % 2 === 1 ? 1 : -1) * SWAY[r % SWAY.length])
    }
  }

  // Vertical room: each rank reserves its tallest card or side column, then a stretch of bare trunk.
  // Side columns are centred on their card; the main topic's grow upward, clear of the ground.
  const positions = new Map<string, { x: number; y: number }>()
  const reach = (id: string) => {
    const sides = columns.get(id)
    const stack = Math.max(stackHeight(sides?.left ?? []), stackHeight(sides?.right ?? []))
    const half = height(id) / 2
    if (id === root?.id) return { above: Math.max(half, stack - half), below: half }
    return { above: Math.max(half, stack / 2), below: Math.max(half, stack / 2) }
  }
  const centerY = new Map<string, number>()
  let top = 0
  for (const r of rankList) {
    const row = rows.get(r) as string[]
    const below = Math.max(...row.map((id) => reach(id).below))
    const above = Math.max(...row.map((id) => reach(id).above))
    const center = r === rankList[0] ? (root && row.includes(root.id) ? height(root.id) / 2 : below) : top - OLIVE_TRUNK_GAP - below
    for (const id of row) centerY.set(id, center)
    top = center - above
  }

  for (const id of trunkIds) {
    const cx = centerX.get(id) as number
    const cy = centerY.get(id) as number
    positions.set(id, { x: cx - OLIVE_CARD_WIDTH / 2, y: cy - height(id) / 2 })
    for (const side of ['left', 'right'] as const) {
      const stack = columns.get(id)?.[side] ?? []
      if (stack.length === 0) continue
      const total = stackHeight(stack)
      let y = id === root?.id ? cy + height(id) / 2 - total : cy - total / 2
      const x = side === 'right' ? cx + OLIVE_CARD_WIDTH / 2 + OLIVE_TWIG : cx - OLIVE_CARD_WIDTH / 2 - OLIVE_TWIG - OLIVE_SIDE_WIDTH
      for (const member of stack) {
        positions.set(member, { x, y })
        y += height(member) + STACK_GAP
      }
    }
  }

  // Unconnected or looping steps (only possible in an unsaved draft) wait in one row above the tree.
  const spare = nodes.filter((node) => role.get(node.id) === 'spare').map((node) => node.id).sort(byX)
  if (spare.length > 0) {
    const tallest = Math.max(...spare.map(height))
    const rowY = (trunkIds.length > 0 ? top - OLIVE_TRUNK_GAP : 0) - tallest
    const width = spare.length * OLIVE_CARD_WIDTH + (spare.length - 1) * STRAND_GAP
    const spareRank = rankList.length > 0 ? rankList[rankList.length - 1] + 1 : 0
    spare.forEach((id, i) => {
      positions.set(id, { x: -width / 2 + i * (OLIVE_CARD_WIDTH + STRAND_GAP), y: rowY })
      rank.set(id, spareRank)
    })
  }

  const edgeKind = new Map<string, OliveEdgeKind>()
  for (const key of seen) {
    const [source, target] = key.split('\u0000')
    const item = sideItems.get(target)
    edgeKind.set(
      key,
      role.get(source) === 'trunk' && role.get(target) === 'trunk'
        ? 'trunk'
        : item?.parent === source
          ? item.depth === 0 ? 'twig' : 'subtwig'
          : 'link',
    )
  }

  return { positions, heights, rank, role, sideItems, edgeKind, merges, rootId: root?.id ?? null }
}
