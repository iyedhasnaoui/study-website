import type { Edge, Node } from '@xyflow/react'

import type { RoadmapGraphResponseDto } from '../types'
import { nodeId, toFlowEdges, toFlowNodes, type FlowNode } from '../components/flowGraph'
import { OLIVE_CARD_WIDTH, oliveLayout } from './oliveLayout'

export const OLIVE_TRUNK_ID = 'olive-trunk'
export const OLIVE_TRUNK_WIDTH = 640
/** How far the trunk tucks up under the main topic's card. */
const TRUNK_OVERLAP = 24

export interface OliveNodeExtras {
  /** Two or more branches grow into this step: they meet at a knot under it. */
  merge: boolean
  /** A gate with branches: they leave from one knot above it. */
  gateKnot: boolean
  /** Set on notes drawn beside their step. */
  side: 'left' | 'right' | null
}

export type OliveFlowNode = Node<FlowNode['data'] & { olive: OliveNodeExtras }, 'oliveNode'>
export type OliveTrunkNode = Node<Record<string, never>, 'oliveTrunk'>

export interface OliveEdgeData extends Record<string, unknown> {
  /** A twig to a note beside its step, or a branch growing up to the next step. */
  kind: 'branch' | 'twig'
  /** Distance of each end from the main topic: branches thin out as they climb. */
  sourceRank: number
  targetRank: number
  /** Branches leave a gate from one knot above it. */
  fromGate: boolean
  /** Branches into a merge end at the knot under it. */
  intoMerge: boolean
  side: 'left' | 'right' | null
  /** Optional steps hang on lighter branches. */
  optional: boolean
}

export type OliveFlowEdge = Edge<OliveEdgeData, 'oliveBranch'>

/** How many ranks above the main topic the first view shows. */
const FIRST_VIEW_RANKS = 2

export function toOliveFlow(graph: RoadmapGraphResponseDto) {
  const flowNodes = toFlowNodes(graph)
  const flowEdges = toFlowEdges(graph)
  const layout = oliveLayout(
    graph.nodes.map((node) => ({ id: nodeId(node.id), nodeType: node.nodeType, positionX: node.positionX })),
    flowEdges,
  )
  const dataById = new Map(flowNodes.map((node) => [node.id, node.data]))
  const hasBranches = new Set(
    flowEdges.filter((edge) => layout.sideNotes.get(edge.target)?.parent !== edge.source).map((edge) => edge.source),
  )

  const nodes: (OliveFlowNode | OliveTrunkNode)[] = flowNodes.map((node) => ({
    ...node,
    type: 'oliveNode',
    position: layout.positions.get(node.id) ?? node.position,
    data: {
      ...node.data,
      olive: {
        merge: layout.merges.has(node.id),
        gateKnot: node.data.gate && hasBranches.has(node.id),
        side: layout.sideNotes.get(node.id)?.side ?? null,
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
    const note = layout.sideNotes.get(edge.target)
    const isTwig = note?.parent === edge.source
    return {
      id: edge.id,
      source: edge.source,
      target: edge.target,
      type: 'oliveBranch',
      selectable: false,
      focusable: false,
      data: {
        kind: isTwig ? 'twig' : 'branch',
        sourceRank: layout.rank.get(edge.source) ?? 0,
        targetRank: layout.rank.get(edge.target) ?? 0,
        fromGate: !isTwig && Boolean(dataById.get(edge.source)?.gate),
        intoMerge: !isTwig && layout.merges.has(edge.target),
        side: isTwig ? note.side : null,
        optional: dataById.get(edge.target)?.nodeType === 'OPTIONAL',
      },
    }
  })

  // The reader starts at the trunk with the first steps above it, then climbs.
  const firstView = nodes
    .filter((node) => node.id === OLIVE_TRUNK_ID || (layout.rank.get(node.id) ?? Infinity) <= FIRST_VIEW_RANKS)
    .map((node) => ({ id: node.id }))

  return { nodes, edges, firstView }
}

/** Distance from a gate's card to the knot its branches leave from (px). */
export const OLIVE_GATE_KNOT = 20
/** Distance from a merge's card to the knot its branches meet at (px). */
export const OLIVE_MERGE_KNOT = 16
