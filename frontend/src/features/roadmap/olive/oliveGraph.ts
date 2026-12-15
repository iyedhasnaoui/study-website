import type { Edge, Node } from '@xyflow/react'

import type { RoadmapGraphResponseDto } from '../types'
import { toFlowEdges, toFlowNodes, type FlowNode } from '../components/flowGraph'
import type { OliveCrownNode } from './OliveCrown'
import { oliveDecor } from './oliveDecor'
import { OLIVE_CARD_WIDTH, oliveEdgeKey, oliveLayout, type OliveEdgeKind, type OliveRole, type OliveSide } from './oliveLayout'

export const OLIVE_TRUNK_ID = 'olive-trunk'
export const OLIVE_CROWN_ID = 'olive-crown'
/** The trunk and crown are drawn as nodes, but they are decor: no card, no selection. */
export const isOliveDecorId = (id: string) => id === OLIVE_TRUNK_ID || id === OLIVE_CROWN_ID
export const OLIVE_TRUNK_WIDTH = 640
/** How far the trunk tucks up under the main topic's card. */
const TRUNK_OVERLAP = 24

export interface OliveNodeExtras {
  /** Two or more branches grow into this step: they meet at a knot under it. */
  merge: boolean
  /** A gate the trunk grows on from: its strands leave from one knot above it. */
  gateKnot: boolean
  /** On the trunk, hanging beside it, or parked above the tree (unsaved draft): sets the card width. */
  role: OliveRole
}

export type OliveFlowNode = Node<FlowNode['data'] & { olive: OliveNodeExtras }, 'oliveNode'>
export type OliveTrunkNode = Node<Record<string, never>, 'oliveTrunk'>

export interface OliveEdgeData extends Record<string, unknown> {
  /** Trunk to the next step, twig out to a side item, short twig down its column, or any other link. */
  kind: OliveEdgeKind
  /** Distance of each end from the main topic: the trunk thins slowly as it climbs. */
  sourceRank: number
  targetRank: number
  /** One of several strands of a fork: a little thinner than the single trunk. */
  strand: boolean
  /** Strands leave a gate from one knot above it. */
  fromGate: boolean
  /** Strands into a merge end at the knot under it. */
  intoMerge: boolean
  /** Twigs: which side of the trunk, and their place among the twigs leaving that side. */
  side: OliveSide | null
  twigIndex: number
  twigCount: number
  /** A bare stretch of the single trunk (not a fork strand) carries one small sprig, on this side. */
  sprig: OliveSide | null
  /** Optional side items hang on a lighter twig with olives at its tip. */
  optional: boolean
}

export type OliveFlowEdge = Edge<OliveEdgeData, 'oliveBranch'>

/** How many ranks above the main topic the first view shows. */
const FIRST_VIEW_RANKS = 2

export function toOliveFlow(graph: RoadmapGraphResponseDto) {
  return toOliveFlowFrom(toFlowNodes(graph), toFlowEdges(graph), graph.roadmapId)
}

/**
 * The olive tree for any classic nodes and edges, saved or not: the editor draws its unsaved graph
 * with it. The classic x only orders siblings; everything else is laid out automatically.
 */
export function toOliveFlowFrom(flowNodes: FlowNode[], flowEdges: Pick<Edge, 'id' | 'source' | 'target'>[], seed: number | string) {
  const layout = oliveLayout(
    flowNodes.map((node) => ({
      id: node.id,
      nodeType: node.data.nodeType,
      positionX: node.position.x,
      text: { title: node.data.title, description: node.data.description, gate: node.data.gate, hasLink: node.data.linkedRoadmapId != null },
    })),
    flowEdges,
  )
  const dataById = new Map(flowNodes.map((node) => [node.id, node.data]))
  const kindOf = (edge: { source: string; target: string }) => layout.edgeKind.get(oliveEdgeKey(edge.source, edge.target)) ?? 'link'
  const trunkEdges = flowEdges.filter((edge) => kindOf(edge) === 'trunk')
  const growsTrunk = new Set(trunkEdges.map((edge) => edge.source))
  const hasSideItems = new Set([...layout.sideItems.values()].map((item) => item.anchor))
  const rankSize = new Map<number, number>()
  for (const [id, role] of layout.role) {
    if (role === 'trunk') rankSize.set(layout.rank.get(id) as number, (rankSize.get(layout.rank.get(id) as number) ?? 0) + 1)
  }

  // Only id and data carry over: classic sizes, drag and selection state belong to the classic board.
  const nodes: (OliveFlowNode | OliveTrunkNode | OliveCrownNode)[] = flowNodes.map((node) => ({
    id: node.id,
    type: 'oliveNode',
    position: layout.positions.get(node.id) ?? node.position,
    data: {
      ...node.data,
      olive: {
        merge: layout.merges.has(node.id),
        gateKnot: node.data.gate && growsTrunk.has(node.id),
        role: layout.role.get(node.id) ?? 'spare',
      },
    },
  }))

  const root = layout.rootId ? layout.positions.get(layout.rootId) : undefined
  if (root) {
    // Decorative ground and trunk under the main topic: drawn as a node so it pans and zooms
    // with the tree, but it can't be selected, focused or read out.
    nodes.unshift({
      id: OLIVE_TRUNK_ID,
      type: 'oliveTrunk',
      position: { x: root.x + OLIVE_CARD_WIDTH / 2 - OLIVE_TRUNK_WIDTH / 2, y: root.y + TRUNK_OVERLAP },
      data: {},
      selectable: false,
      focusable: false,
      draggable: false,
      zIndex: -1,
      domAttributes: { 'aria-hidden': true },
    })
  }

  const edges: OliveFlowEdge[] = flowEdges.map((edge) => {
    const kind = kindOf(edge)
    const item = layout.sideItems.get(edge.target)
    const sourceRank = layout.rank.get(edge.source) ?? 0
    const targetRank = layout.rank.get(edge.target) ?? 0
    const isTrunk = kind === 'trunk'
    const strand = isTrunk && ((rankSize.get(sourceRank) ?? 1) > 1 || (rankSize.get(targetRank) ?? 1) > 1)
    return {
      id: edge.id,
      source: edge.source,
      target: edge.target,
      type: 'oliveBranch',
      selectable: false,
      focusable: false,
      data: {
        kind,
        sourceRank,
        targetRank,
        strand,
        fromGate: isTrunk && Boolean(dataById.get(edge.source)?.gate),
        intoMerge: isTrunk && layout.merges.has(edge.target),
        side: kind === 'twig' || kind === 'subtwig' ? (item?.side ?? null) : null,
        twigIndex: kind === 'twig' ? (item?.index ?? 0) : 0,
        twigCount: kind === 'twig' ? (item?.count ?? 1) : 1,
        sprig: isTrunk && !strand && !hasSideItems.has(edge.source) ? (sourceRank % 2 === 0 ? 'right' : 'left') : null,
        optional: kind !== 'trunk' && dataById.get(edge.target)?.nodeType === 'OPTIONAL',
      },
    }
  })

  // Foliage behind everything, seeded by the roadmap so it looks the same every time. Not part of
  // `firstView`, and a 1px node, so fit-to-view and the first scroll position don't change.
  const decor = oliveDecor(layout, edges.map(({ source, target, data }) => ({ source, target, data: data as OliveEdgeData })), `${seed}:${[...layout.positions.keys()].sort().join(',')}`)
  if (decor.shoots.length > 0) {
    nodes.unshift({
      id: OLIVE_CROWN_ID,
      type: 'oliveCrown',
      position: decor.origin,
      width: 1,
      height: 1,
      data: { decor },
      selectable: false,
      focusable: false,
      draggable: false,
      zIndex: -2,
      domAttributes: { 'aria-hidden': true },
    })
  }

  // The reader starts at the trunk with the first steps above it, then climbs. Side items are left
  // out so the view stays centred on the trunk; they show around it.
  const firstView = nodes
    .filter(
      (node) =>
        node.id === OLIVE_TRUNK_ID ||
        (layout.role.get(node.id) === 'trunk' && (layout.rank.get(node.id) as number) <= FIRST_VIEW_RANKS),
    )
    .map((node) => ({ id: node.id }))

  return { nodes, edges, firstView }
}

export { OLIVE_GATE_KNOT, OLIVE_MERGE_KNOT } from './oliveBranchPath'
