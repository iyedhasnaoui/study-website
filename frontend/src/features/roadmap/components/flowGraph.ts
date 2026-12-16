import { MarkerType, type Edge, type Node } from '@xyflow/react'

import type { RoadmapGraphResponseDto } from '../types'
import { RoadmapFlowNode, type RoadmapFlowNodeData } from './RoadmapFlowNode'
import { RoadmapFloatingEdge } from './RoadmapFloatingEdge'

export type FlowNode = Node<RoadmapFlowNodeData>

export const nodeTypes = { roadmapNode: RoadmapFlowNode }
export const edgeTypes = { floating: RoadmapFloatingEdge }

export const EDGE_DEFAULTS = {
  type: 'floating',
  sourceHandle: 'right',
  targetHandle: 'left',
  markerEnd: { type: MarkerType.ArrowClosed, width: 12, height: 12, color: 'var(--muted)' },
} as const

export const nodeId = (dbId: number) => `n${dbId}`
export const edgeId = (source: string, target: string) => `${source}->${target}`

export function toFlowNodes(graph: RoadmapGraphResponseDto): FlowNode[] {
  return graph.nodes.map((node) => ({
    id: nodeId(node.id),
    type: 'roadmapNode',
    position: { x: node.positionX, y: node.positionY },
    data: {
      dbId: node.id,
      title: node.title,
      description: node.description,
      content: node.content,
      nodeType: node.nodeType,
      gate: node.gate,
      linkedRoadmapId: node.linkedRoadmapId,
      links: node.links ?? [],
      vouches: node.vouches ?? [],
    },
  }))
}

export function toFlowEdges(graph: RoadmapGraphResponseDto): Edge[] {
  return graph.edges.map((edge) => ({
    ...EDGE_DEFAULTS,
    id: edgeId(nodeId(edge.sourceNodeId), nodeId(edge.targetNodeId)),
    source: nodeId(edge.sourceNodeId),
    target: nodeId(edge.targetNodeId),
  }))
}
