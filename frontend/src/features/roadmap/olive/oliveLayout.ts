import type { RoadmapNodeType } from '../types'

/** Sizes shared by the layout, the node card and the trunk drawing (px, flow coordinates). */
export const OLIVE_CARD_WIDTH = 176
export const OLIVE_NOTE_WIDTH = 144
/** Vertical distance between the tops of two ranks: room for a card plus a visible branch. */
export const OLIVE_RANK_GAP = 176
const SIBLING_GAP = 40
/** Length of the twig between a step and a note hanging beside it. */
export const OLIVE_TWIG = 40
const NOTE_STACK = 64

export interface OliveInputNode {
  id: string
  nodeType: RoadmapNodeType
  /** The author's stored x: keeps their left/right intent inside a rank. */
  positionX: number
}

export interface OliveInputEdge {
  source: string
  target: string
}

export interface OliveLayout {
  /** Top-left corner of each card. */
  positions: Map<string, { x: number; y: number }>
  /** Distance from the main topic along the longest path (notes take their step's rank). */
  rank: Map<string, number>
  /** Notes drawn beside the step they hang from, and on which side. */
  sideNotes: Map<string, { parent: string; side: 'left' | 'right' }>
  /** Steps that two or more branches grow into. */
  merges: Set<string>
  /** The main topic's id, or null when the graph has none. */
  rootId: string | null
}

/**
 * Lays a roadmap out as a tree growing upward from the main topic, ignoring stored positions
 * except for the left/right order inside a rank. Ranks are longest paths, so a step that merges
 * several branches always sits above all of them. Pure; at most 25 nodes, so cost is negligible.
 */
export function oliveLayout(nodes: OliveInputNode[], edges: OliveInputEdge[]): OliveLayout {
  const byId = new Map(nodes.map((node) => [node.id, node]))
  const outgoing = new Map<string, string[]>()
  const incoming = new Map<string, string[]>()
  const seen = new Set<string>()
  for (const { source, target } of edges) {
    const key = `${source}\u0000${target}`
    if (seen.has(key) || source === target || !byId.has(source) || !byId.has(target)) continue
    seen.add(key)
    outgoing.set(source, [...(outgoing.get(source) ?? []), target])
    incoming.set(target, [...(incoming.get(target) ?? []), source])
  }

  // A note with one parent and nothing after it hangs beside that parent instead of taking a rank.
  const sideNotes = new Map<string, { parent: string; side: 'left' | 'right' }>()
  const notesOf = new Map<string, string[]>()
  for (const node of [...nodes].sort((a, b) => a.positionX - b.positionX)) {
    const parents = incoming.get(node.id) ?? []
    if (node.nodeType !== 'NOTE' || parents.length !== 1 || (outgoing.get(node.id)?.length ?? 0) > 0) continue
    const parent = parents[0]
    const siblings = notesOf.get(parent) ?? []
    // Alternate sides, starting on the side the author drew the first one.
    const firstRight = node.positionX >= (byId.get(parent)?.positionX ?? 0)
    const side = (siblings.length % 2 === 0) === firstRight ? 'right' : 'left'
    sideNotes.set(node.id, { parent, side })
    notesOf.set(parent, [...siblings, node.id])
  }

  const branchChildren = (id: string) => (outgoing.get(id) ?? []).filter((next) => !sideNotes.has(next))
  const branchParents = (id: string) => (incoming.get(id) ?? []).filter((prev) => !sideNotes.has(prev))

  const merges = new Set(
    nodes.filter((node) => !sideNotes.has(node.id) && branchParents(node.id).length > 1).map((node) => node.id),
  )

  const root = nodes.find((node) => node.nodeType === 'ROOT') ?? null
  const rank = new Map<string, number>()

  if (root) {
    // Kahn's algorithm over what the main topic reaches; anything on a loop never settles.
    const reachable = new Set([root.id])
    const queue = [root.id]
    while (queue.length > 0) {
      for (const next of branchChildren(queue.shift() as string)) {
        if (!reachable.has(next)) {
          reachable.add(next)
          queue.push(next)
        }
      }
    }
    const inDegree = new Map<string, number>()
    for (const id of reachable) {
      inDegree.set(id, branchParents(id).filter((parent) => reachable.has(parent)).length)
    }
    const ready = [...reachable].filter((id) => inDegree.get(id) === 0)
    rank.set(root.id, 0)
    while (ready.length > 0) {
      const id = ready.shift() as string
      if (!rank.has(id)) rank.set(id, 0)
      for (const next of branchChildren(id)) {
        rank.set(next, Math.max(rank.get(next) ?? 0, (rank.get(id) as number) + 1))
        const remaining = (inDegree.get(next) as number) - 1
        inDegree.set(next, remaining)
        if (remaining === 0) ready.push(next)
      }
    }
    // Ranks of nodes still waiting on a loop are not final; they go to the spare row below.
    for (const [id, degree] of inDegree) if (degree > 0) rank.delete(id)
  }

  // Unconnected steps (only possible in an unsaved draft) wait in one row above the tree.
  const placedRanks = [...rank.values()]
  const spareRank = (placedRanks.length > 0 ? Math.max(...placedRanks) : -1) + 1
  for (const node of nodes) {
    if (!sideNotes.has(node.id) && !rank.has(node.id)) rank.set(node.id, spareRank)
  }

  // Horizontal room a step needs on each side of its centre, notes included.
  const extent = (id: string) => {
    const notes = (notesOf.get(id) ?? []).map((note) => sideNotes.get(note)?.side)
    const reach = OLIVE_CARD_WIDTH / 2
    const noteReach = reach + OLIVE_TWIG + OLIVE_NOTE_WIDTH
    return {
      left: notes.includes('left') ? noteReach : reach,
      right: notes.includes('right') ? noteReach : reach,
    }
  }

  const centerX = new Map<string, number>()
  const rows = new Map<number, string[]>()
  for (const node of nodes) {
    if (sideNotes.has(node.id)) continue
    const r = rank.get(node.id) as number
    rows.set(r, [...(rows.get(r) ?? []), node.id])
  }

  for (const r of [...rows.keys()].sort((a, b) => a - b)) {
    // Siblings that share the same parents form a group centred above those parents.
    const groups = new Map<string, { want: number; ids: string[] }>()
    for (const id of rows.get(r) as string[]) {
      const parents = branchParents(id).filter((parent) => centerX.has(parent)).sort()
      const want = parents.length > 0
        ? parents.reduce((sum, parent) => sum + (centerX.get(parent) as number), 0) / parents.length
        : (byId.get(id) as OliveInputNode).positionX
      const key = parents.length > 0 ? parents.join('\u0000') : `\u0001${id}`
      const group = groups.get(key) ?? { want, ids: [] }
      group.ids.push(id)
      groups.set(key, group)
    }

    const order = (a: string, b: string) =>
      (byId.get(a) as OliveInputNode).positionX - (byId.get(b) as OliveInputNode).positionX
    const items: { id: string; want: number }[] = []
    const sortedGroups = [...groups.values()]
      .map((group) => ({ ...group, ids: group.ids.sort(order) }))
      .sort((a, b) => a.want - b.want || order(a.ids[0], b.ids[0]))
    for (const group of sortedGroups) {
      const step = OLIVE_CARD_WIDTH + SIBLING_GAP
      group.ids.forEach((id, index) => {
        items.push({ id, want: group.want + (index - (group.ids.length - 1) / 2) * step })
      })
    }

    // Sweep left to right without overlaps, then shift the row back over its parents on average.
    const placed: number[] = []
    items.forEach((item, index) => {
      if (index === 0) {
        placed.push(item.want)
        return
      }
      const previous = items[index - 1]
      const min = placed[index - 1] + extent(previous.id).right + SIBLING_GAP + extent(item.id).left
      placed.push(Math.max(item.want, min))
    })
    const drift = items.length > 0 && r > 0
      ? items.reduce((sum, item, index) => sum + placed[index] - item.want, 0) / items.length
      : 0
    items.forEach((item, index) => centerX.set(item.id, placed[index] - drift))
  }

  const positions = new Map<string, { x: number; y: number }>()
  for (const [id, x] of centerX) {
    positions.set(id, { x: x - OLIVE_CARD_WIDTH / 2, y: -(rank.get(id) as number) * OLIVE_RANK_GAP })
  }

  for (const [parent, notes] of notesOf) {
    const anchor = positions.get(parent)
    if (!anchor) continue
    const stacked = { left: 0, right: 0 }
    for (const note of notes) {
      const { side } = sideNotes.get(note) as { side: 'left' | 'right' }
      const x = side === 'right'
        ? anchor.x + OLIVE_CARD_WIDTH + OLIVE_TWIG
        : anchor.x - OLIVE_TWIG - OLIVE_NOTE_WIDTH
      positions.set(note, { x, y: anchor.y + stacked[side] * NOTE_STACK })
      rank.set(note, rank.get(parent) as number)
      stacked[side]++
    }
  }

  return { positions, rank, sideNotes, merges, rootId: root?.id ?? null }
}
