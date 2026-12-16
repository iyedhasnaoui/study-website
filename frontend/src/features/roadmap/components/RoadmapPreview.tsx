import { useCallback, useMemo, useRef, useState } from 'react'
import {
  Background,
  BackgroundVariant,
  Controls,
  ReactFlow,
  useNodesState,
  type Node,
  type ReactFlowInstance,
} from '@xyflow/react'

import type { RoadmapGraphResponseDto } from '../types'
import { edgeTypes, nodeId, nodeTypes, toFlowEdges, toFlowNodes } from './flowGraph'
import { NODE_TYPE_LABELS, type RoadmapFlowNodeData } from './RoadmapFlowNode'
import { isOliveDecorId, toOliveFlow } from '../olive/oliveGraph'
import { OliveBranchEdge } from '../olive/OliveBranchEdge'
import { OliveCrown } from '../olive/OliveCrown'
import { OliveNode } from '../olive/OliveNode'
import { OliveTrunk } from '../olive/OliveTrunk'
import type { RoadmapViewMode } from '../olive/RoadmapViewToggle'
import { RoadmapNodePanel } from './RoadmapNodePanel'
import { RoadmapOverlayPanel } from './RoadmapOverlayPanel'
import { useFocusSelectedNode } from './useFocusSelectedNode'

import '@xyflow/react/dist/style.css'
import '../roadmap.css'

interface RoadmapPreviewProps {
  graph: RoadmapGraphResponseDto
  /** Deep-link target: starts selected and centred. */
  focusNodeId?: number | null
  /** Admin review of an edit: steps it adds or changes get a marker (CSS class on the node only). */
  highlight?: { added: number[]; changed: number[] }
  /** Classic board at the author's positions, or the olive tree laid out automatically. Remount (key) to switch. */
  mode?: RoadmapViewMode
  /** Readers may vouch for steps from the panel (not in the admin review preview). */
  allowVouching?: boolean
}

const oliveNodeTypes = { oliveNode: OliveNode, oliveTrunk: OliveTrunk, oliveCrown: OliveCrown }
const oliveEdgeTypes = { oliveBranch: OliveBranchEdge }

function highlightClass(dbId: number | null, highlight?: RoadmapPreviewProps['highlight']) {
  if (!highlight || dbId === null) return undefined
  if (highlight.added.includes(dbId)) return 'is-diff-added'
  return highlight.changed.includes(dbId) ? 'is-diff-changed' : undefined
}

export function RoadmapPreview({ graph, focusNodeId, highlight, mode = 'classic', allowVouching = false }: RoadmapPreviewProps) {
  const focusId = focusNodeId ? nodeId(focusNodeId) : null
  const olive = useMemo(() => (mode === 'olive' ? toOliveFlow(graph) : null), [graph, mode])
  // React Flow owns the selection; the state only keeps its node measurements and selected flags.
  const [nodes, setNodes, onNodesChange] = useNodesState<Node>(
    (olive?.nodes ?? toFlowNodes(graph)).map((node): Node =>
      isOliveDecorId(node.id)
        ? node
        : {
            ...node,
            selected: node.id === focusId,
            className: highlightClass((node.data as RoadmapFlowNodeData).dbId, highlight),
          },
    ),
  )
  const edges = useMemo(
    () => olive?.edges ?? toFlowEdges(graph).map((edge) => ({ ...edge, selectable: false })),
    [graph, olive],
  )
  const selectedNode = nodes.find((node) => node.selected) as Node<RoadmapFlowNodeData> | undefined
  const boardRef = useRef<HTMLDivElement>(null)
  const [flow, setFlow] = useState<ReactFlowInstance | null>(null)
  const [panelId] = useFocusSelectedNode(flow, boardRef, selectedNode?.id ?? null, focusId)
  const closePanel = useCallback(
    () => setNodes((current) => current.map((node) => ({ ...node, selected: false }))),
    [setNodes],
  )

  return (
    <div
      ref={boardRef}
      className={`roadmap-card roadmap-board roadmap-preview${olive ? ' roadmap-board--olive' : ''} relative min-h-120 w-full flex-1 overflow-hidden`}
    >
      {/* Out of flow, so React Flow gets a definite height from a flexible parent. */}
      <div className="absolute inset-0">
        <ReactFlow
          nodes={nodes}
          edges={edges}
          nodeTypes={olive ? oliveNodeTypes : nodeTypes}
          edgeTypes={olive ? oliveEdgeTypes : edgeTypes}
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
              : olive
                ? // Readable from the start, even on a phone: the reader pans out to the side branches.
                  { nodes: olive.firstView, maxZoom: 1, minZoom: 0.75 }
                : { maxZoom: 1 }
          }
          minZoom={0.2}
          maxZoom={2.5}
        >
          {olive ? null : <Background variant={BackgroundVariant.Dots} gap={18} size={1} />}
          {/* Olive opens on the trunk, so it offers a way to see the whole tree. */}
          <Controls showInteractive={false} showFitView={Boolean(olive)} />
        </ReactFlow>
      </div>

      {selectedNode && panelId === selectedNode.id ? (
        <RoadmapOverlayPanel
          key={selectedNode.id}
          label={NODE_TYPE_LABELS[selectedNode.data.nodeType]}
          onClose={closePanel}
        >
          <RoadmapNodePanel data={selectedNode.data} vouchRoadmapId={allowVouching ? graph.roadmapId : undefined} roadmapAuthorId={graph.authorId} />
        </RoadmapOverlayPanel>
      ) : null}
    </div>
  )
}
