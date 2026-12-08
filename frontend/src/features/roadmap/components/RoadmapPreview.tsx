import { useCallback, useMemo, useRef, useState } from 'react'
import {
  Background,
  BackgroundVariant,
  Controls,
  ReactFlow,
  useNodesState,
  type ReactFlowInstance,
} from '@xyflow/react'

import type { RoadmapGraphResponseDto } from '../types'
import { edgeTypes, nodeId, nodeTypes, toFlowEdges, toFlowNodes, type FlowNode } from './flowGraph'
import { NODE_TYPE_LABELS } from './RoadmapFlowNode'
import { RoadmapNodePanel } from './RoadmapNodePanel'
import { RoadmapOverlayPanel } from './RoadmapOverlayPanel'
import { useFocusSelectedNode } from './useFocusSelectedNode'

import '@xyflow/react/dist/style.css'
import '../roadmap.css'

interface RoadmapPreviewProps {
  graph: RoadmapGraphResponseDto
  /** Deep-link target: starts selected and centred. */
  focusNodeId?: number | null
}

export function RoadmapPreview({ graph, focusNodeId }: RoadmapPreviewProps) {
  const focusId = focusNodeId ? nodeId(focusNodeId) : null
  // React Flow owns the selection; the state only keeps its node measurements and selected flags.
  const [nodes, setNodes, onNodesChange] = useNodesState<FlowNode>(
    toFlowNodes(graph).map((node) => ({ ...node, selected: node.id === focusId })),
  )
  const edges = useMemo(
    () => toFlowEdges(graph).map((edge) => ({ ...edge, selectable: false })),
    [graph],
  )
  const selectedNode = nodes.find((node) => node.selected)
  const boardRef = useRef<HTMLDivElement>(null)
  const [flow, setFlow] = useState<ReactFlowInstance<FlowNode> | null>(null)
  const [panelId] = useFocusSelectedNode(flow, boardRef, selectedNode?.id ?? null, focusId)
  const closePanel = useCallback(
    () => setNodes((current) => current.map((node) => ({ ...node, selected: false }))),
    [setNodes],
  )

  return (
    <div
      ref={boardRef}
      className="roadmap-card roadmap-board roadmap-preview relative min-h-120 w-full flex-1 overflow-hidden"
    >
      {/* Out of flow, so React Flow gets a definite height from a flexible parent. */}
      <div className="absolute inset-0">
        <ReactFlow<FlowNode>
          nodes={nodes}
          edges={edges}
          nodeTypes={nodeTypes}
          edgeTypes={edgeTypes}
          onNodesChange={onNodesChange}
          onInit={setFlow}
          nodesDraggable={false}
          nodesConnectable={false}
          edgesFocusable={false}
          deleteKeyCode={null}
          selectionKeyCode={null}
          multiSelectionKeyCode={null}
          // The wheel belongs to the page, not the board.
          zoomOnScroll={false}
          panOnScroll={false}
          preventScrolling={false}
          fitView
          fitViewOptions={
            nodes.some((node) => node.id === focusId)
              ? { nodes: [{ id: focusId as string }], maxZoom: 1.2 }
              : { maxZoom: 1 }
          }
          minZoom={0.2}
          maxZoom={2.5}
        >
          <Background variant={BackgroundVariant.Dots} gap={18} size={1} />
          <Controls showInteractive={false} showFitView={false} />
        </ReactFlow>
      </div>

      {selectedNode && panelId === selectedNode.id ? (
        <RoadmapOverlayPanel
          key={selectedNode.id}
          label={NODE_TYPE_LABELS[selectedNode.data.nodeType]}
          onClose={closePanel}
        >
          <RoadmapNodePanel data={selectedNode.data} />
        </RoadmapOverlayPanel>
      ) : null}
    </div>
  )
}
