import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import {
  Background,
  BackgroundVariant,
  ConnectionMode,
  Controls,
  Panel,
  ReactFlow,
  ReactFlowProvider,
  addEdge,
  useEdgesState,
  useNodesState,
  useReactFlow,
  type Connection,
  type Edge,
  type NodeChange,
  type OnBeforeDelete,
} from '@xyflow/react'

import {
  extractErrorMessage,
  extractRoadmapNode,
  getRoadmapGraph,
  saveRoadmapGraph,
} from '../api/roadmapApi'
import { checkGraph, exclusiveBranchSize, MAX_NODES, MIN_NODES } from '../graphRules'
import type { RoadmapGraphResponseDto, RoadmapGraphSaveDto, RoadmapNodeType } from '../types'
import {
  EDGE_DEFAULTS,
  edgeId,
  edgeTypes,
  nodeId,
  nodeTypes,
  toFlowEdges,
  toFlowNodes,
  type FlowNode,
} from './flowGraph'
import { NODE_TYPE_LABELS, type RoadmapFlowNodeData } from './RoadmapFlowNode'
import { RoadmapNodeInspector } from './RoadmapNodeInspector'
import { RoadmapOverlayPanel } from './RoadmapOverlayPanel'
import { useFocusSelectedNode } from './useFocusSelectedNode'

import '@xyflow/react/dist/style.css'

interface RoadmapGraphEditorProps {
  roadmapId: number
  graph: RoadmapGraphResponseDto
  canEdit: boolean
  /** Deep-link target: selects and centres this node once the canvas has measured its nodes. */
  focusNodeId?: number | null
  onDirtyChange?: (dirty: boolean) => void
  onSave?: (graph: RoadmapGraphResponseDto) => void
  /** Page header content; the save button is placed after it. */
  topBar?: ReactNode
}

export function RoadmapGraphEditor(props: RoadmapGraphEditorProps) {
  return (
    <ReactFlowProvider>
      <GraphCanvas {...props} />
    </ReactFlowProvider>
  )
}

function GraphCanvas({
  roadmapId,
  graph,
  canEdit,
  focusNodeId,
  onDirtyChange,
  onSave,
  topBar,
}: RoadmapGraphEditorProps) {
  const [nodes, setNodes, onNodesChange] = useNodesState<FlowNode>([])
  const [edges, setEdges, onEdgesChange] = useEdgesState<Edge>([])
  const [selectedId, setSelectedId] = useState<string | null>(
    focusNodeId ? nodeId(focusNodeId) : null,
  )
  const [isDirty, setIsDirty] = useState(false)
  const [isSaving, setIsSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [savedAt, setSavedAt] = useState<string | null>(null)
  const [isExtracting, setIsExtracting] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  const nextTempId = useRef(0)
  const canvasRef = useRef<HTMLDivElement>(null)
  const connectStartNode = useRef<string | null>(null)
  const flow = useReactFlow<FlowNode>()
  const { screenToFlowPosition, fitView } = flow
  const [panelId, setPanelId] = useFocusSelectedNode(
    flow,
    canvasRef,
    selectedId,
    focusNodeId ? nodeId(focusNodeId) : null,
  )

  const applyGraph = useCallback(
    (next: RoadmapGraphResponseDto) => {
      setNodes(toFlowNodes(next))
      setEdges(toFlowEdges(next))
      setIsDirty(false)
    },
    [setEdges, setNodes],
  )

  // Sync nodes and edges when the graph prop changes (e.g., after initial async load)
  // After setting nodes, fit the view so the canvas is usable — fitView on the ReactFlow
  // prop cannot be used because nodes/edges start empty and would produce a broken viewport.
  useEffect(() => {
    applyGraph(graph)
    // Use requestAnimationFrame + setTimeout to let React Flow measure the new nodes before fitting
    requestAnimationFrame(() => {
      setTimeout(() => {
        fitView({ duration: 300 })
      }, 50)
    })
    // Keyed on the nodes and edges only: editing the description or tags must not discard unsaved
    // graph changes.
  }, [graph.nodes, graph.edges, applyGraph, fitView])

  useEffect(() => {
    onDirtyChange?.(isDirty)
  }, [isDirty, onDirtyChange])

  useEffect(() => {
    if (!isDirty) return
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [isDirty])

  useEffect(() => {
    if (!focusNodeId) return
    const target = nodeId(focusNodeId)
    setSelectedId(target)
    setPanelId(target)
    // Centring only works once React Flow has measured the nodes, which happens after first paint.
    const timer = window.setTimeout(
      () => void fitView({ nodes: [{ id: target }], duration: 400, maxZoom: 1.2 }),
      200,
    )
    return () => window.clearTimeout(timer)
  }, [fitView, focusNodeId, setPanelId])

  const selectedNode = useMemo(
    () => nodes.find((node) => node.id === selectedId) ?? null,
    [nodes, selectedId],
  )

  const closePanel = useCallback(() => setSelectedId(null), [])
  const panelNode = selectedNode?.id === panelId ? selectedNode : null

  const handleNodesChange = useCallback(
    (changes: NodeChange<FlowNode>[]) => {
      onNodesChange(changes)
      // A drag emits many intermediate positions; only the final drop is a real change to persist.
      if (changes.some((change) => change.type === 'position' && change.dragging === false)) {
        setIsDirty(true)
      }
    },
    [onNodesChange],
  )

  const handleConnect = useCallback(
    (connection: Connection) => {
      if (!canEdit || connection.source === connection.target) return

      // In loose mode React Flow derives direction from which dot was grabbed, so dragging off a
      // target handle yields a backwards edge. The gesture is what the author means: the node the
      // drag started on is always the source.
      const startedAt = connectStartNode.current
      const flipped = startedAt !== null && startedAt === connection.target
      const source = flipped ? connection.target : connection.source
      const target = flipped ? connection.source : connection.target

      const id = edgeId(source, target)
      if (edges.some((edge) => edge.id === id)) return

      setEdges((current) =>
        addEdge(
          { ...EDGE_DEFAULTS, id, source, target },
          current,
        ),
      )
      setIsDirty(true)
    },
    [canEdit, edges, setEdges],
  )

  const handleAddNode = useCallback(
    (type: RoadmapNodeType) => {
      const id = `tmp-${nextTempId.current++}`
      const bounds = canvasRef.current?.getBoundingClientRect()
      const position = screenToFlowPosition({
        x: (bounds?.left ?? 0) + (bounds?.width ?? 800) / 2,
        y: (bounds?.top ?? 0) + (bounds?.height ?? 600) / 2,
      })

      const node: FlowNode = {
        id,
        type: 'roadmapNode',
        position,
        data: {
          dbId: null,
          title: 'New step',
          description: null,
          content: null,
          nodeType: type,
          gate: false,
          linkedRoadmapId: null,
        },
      }

      setNodes((current) => [...current, node])
      setSelectedId(id)
      // A new step is already in the middle of the board, so open it without moving.
      setPanelId(id)
      setIsDirty(true)
    },
    [screenToFlowPosition, setNodes, setPanelId],
  )

  const patchSelectedNode = useCallback(
    (patch: Partial<RoadmapFlowNodeData>) => {
      if (!selectedId) return
      setNodes((current) =>
        current.map((node) =>
          node.id === selectedId ? { ...node, data: { ...node.data, ...patch } } : node,
        ),
      )
      setIsDirty(true)
    },
    [selectedId, setNodes],
  )

  const removeNode = useCallback(
    (id: string) => {
      setNodes((current) => current.filter((node) => node.id !== id))
      setEdges((current) => current.filter((edge) => edge.source !== id && edge.target !== id))
      setSelectedId((current) => (current === id ? null : current))
      setIsDirty(true)
    },
    [setEdges, setNodes],
  )

  // The main node is the entry point of the roadmap, so the Delete key must not remove it.
  const handleBeforeDelete: OnBeforeDelete<FlowNode> = useCallback(
    async ({ nodes: deleted, edges: deletedEdges }) => {
      if (!canEdit) return false
      const removable = deleted.filter((node) => node.data.nodeType !== 'ROOT')
      if (removable.length === 0 && deletedEdges.length === 0) return false
      setIsDirty(true)
      return { nodes: removable, edges: deletedEdges }
    },
    [canEdit],
  )

  const handleSave = useCallback(async () => {
    setIsSaving(true)
    setError(null)

    const payload: RoadmapGraphSaveDto = {
      nodes: nodes.map((node) => ({
        id: node.data.dbId,
        ref: node.id,
        title: node.data.title.trim() || 'Untitled step',
        description: node.data.description,
        content: node.data.content,
        nodeType: node.data.nodeType,
        positionX: Math.round(node.position.x),
        positionY: Math.round(node.position.y),
        gate: node.data.gate,
      })),
      edges: edges.map((edge) => ({ sourceRef: edge.source, targetRef: edge.target })),
    }

    try {
      const saved = await saveRoadmapGraph(roadmapId, payload)
      applyGraph(saved)
      onSave?.(saved)
      setSavedAt(new Date().toLocaleTimeString())
    } catch (saveError) {
      setError(extractErrorMessage(saveError, 'Unable to save the roadmap graph.'))
    } finally {
      setIsSaving(false)
    }
  }, [applyGraph, edges, nodes, roadmapId])

  const { errors, advisories } = useMemo(() => checkGraph(nodes, edges), [nodes, edges])

  const outgoingCount = useMemo(
    () => (selectedId ? edges.filter((edge) => edge.source === selectedId).length : 0),
    [edges, selectedId],
  )

  const branchSize = useMemo(
    () => (selectedNode && selectedNode.data.nodeType !== 'ROOT'
      ? exclusiveBranchSize(nodes, edges, selectedNode.id)
      : 0),
    [edges, nodes, selectedNode],
  )

  const handleExtract = useCallback(async () => {
    if (!selectedNode?.data.dbId) return

    setIsExtracting(true)
    setError(null)

    try {
      const extracted = await extractRoadmapNode(roadmapId, selectedNode.data.dbId)
      const next = await getRoadmapGraph(roadmapId)
      applyGraph(next)
      onSave?.(next)
      setSelectedId(null)
      setNotice(`"${extracted.title}" is now its own roadmap.`)
    } catch (splitError) {
      setError(extractErrorMessage(splitError, 'Unable to split this branch off.'))
    } finally {
      setIsExtracting(false)
    }
  }, [applyGraph, onSave, roadmapId, selectedNode])

  const saveStatus = isDirty
    ? 'Unsaved changes — press Save graph to store them.'
    : savedAt
      ? `All changes saved at ${savedAt}.`
      : 'Everything is saved.'
  const hasNotes = Boolean(error || notice || (canEdit && (errors.length > 0 || advisories.length > 0)))

  return (
    <div className="flex flex-1 flex-col gap-4">
      <div className="flex flex-wrap items-center gap-4">
        <div className="min-w-0 flex-1">{topBar}</div>
        {canEdit ? (
          <button
            type="button"
            onClick={handleSave}
            disabled={isSaving || !isDirty || errors.length > 0}
            title={errors.length > 0 ? 'Fix the listed problems before saving' : saveStatus}
            className="button button--gold disabled:cursor-not-allowed disabled:opacity-50"
          >
            {isSaving ? 'Saving…' : isDirty ? 'Save graph' : 'Saved'}
          </button>
        ) : null}
      </div>

      <div
        ref={canvasRef}
        className={`roadmap-board relative min-h-120 w-full flex-1 overflow-hidden rounded-2xl border border-gray-200 bg-white shadow-sm dark:border-zinc-800 dark:bg-zinc-950 ${panelNode ? 'roadmap-board--panel-open' : ''}`}
      >
        <div className="absolute inset-0">
          <ReactFlow<FlowNode>
            nodes={nodes}
            edges={edges}
            nodeTypes={nodeTypes}
            edgeTypes={edgeTypes}
            onNodesChange={handleNodesChange}
            onEdgesChange={onEdgesChange}
            onConnect={handleConnect}
            onConnectStart={(_, { nodeId }) => {
              connectStartNode.current = nodeId
            }}
            onConnectEnd={() => {
              connectStartNode.current = null
            }}
            onBeforeDelete={handleBeforeDelete}
            onNodeClick={(_, node) => setSelectedId(node.id)}
            onPaneClick={() => setSelectedId(null)}
            connectionMode={ConnectionMode.Loose}
            nodesDraggable={canEdit}
            nodesConnectable={canEdit}
            elementsSelectable
            deleteKeyCode={['Delete', 'Backspace']}
            minZoom={0.2}
            maxZoom={2.5}
            proOptions={{ hideAttribution: false }}
          >
            <Background variant={BackgroundVariant.Dots} gap={18} size={1} />
            <Controls showInteractive={false} />

            {/* Toolbar, then any messages. Only the boxes themselves take the pointer. */}
            <Panel position="top-left" className="pointer-events-none! flex flex-col items-start gap-2">
              {canEdit ? (
                <div className="pointer-events-auto flex flex-wrap items-center gap-2 rounded-xl border border-gray-200 bg-white/95 p-2 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/90">
                  {(['PRIMARY', 'SECONDARY', 'OPTIONAL', 'NOTE'] as RoadmapNodeType[]).map((type) => (
                    <button
                      key={type}
                      type="button"
                      onClick={() => handleAddNode(type)}
                      className="rounded-full border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-700 transition hover:border-(--gold-400) hover:text-(--gold-600) dark:border-zinc-700 dark:text-zinc-200 dark:hover:border-(--gold-500)/60 dark:hover:text-(--gold-400)"
                    >
                      + {NODE_TYPE_LABELS[type]}
                    </button>
                  ))}

                  <span className="mx-1 h-5 w-px bg-slate-200 dark:bg-zinc-700" />

                  <span
                    className={[
                      'rounded-full px-2 py-1 text-[11px] font-semibold',
                      nodes.length > MAX_NODES
                        ? 'bg-rose-100 text-rose-700 dark:bg-rose-950/50 dark:text-rose-300'
                        : 'text-slate-500 dark:text-zinc-400',
                    ].join(' ')}
                  >
                    {nodes.length}/{MAX_NODES} nodes
                  </span>
                </div>
              ) : null}

              {hasNotes ? (
                // `nowheel` lets the list scroll instead of zooming the board.
                <div className="nowheel pointer-events-auto flex max-h-48 max-w-sm flex-col gap-2 overflow-y-auto text-xs">
                  {error ? (
                    <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                      {error}
                    </div>
                  ) : null}

                  {notice ? (
                    <div className="rounded-xl border border-sky-200 bg-sky-50 px-3 py-2 text-sky-800 dark:border-sky-900/60 dark:bg-sky-950/40 dark:text-sky-200">
                      {notice}
                    </div>
                  ) : null}

                  {canEdit && errors.length > 0 ? (
                    <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                      <p className="font-bold uppercase tracking-wide">Fix before saving</p>
                      <ul className="mt-1 list-disc space-y-1 pl-4">
                        {errors.map((problem) => (
                          <li key={problem}>{problem}</li>
                        ))}
                      </ul>
                    </div>
                  ) : null}

                  {canEdit && advisories.length > 0 ? (
                    <div className="rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/30 dark:text-amber-200">
                      {advisories.map((advice) => (
                        <p key={advice}>{advice}</p>
                      ))}
                      <p className="mt-1 opacity-80">
                        Select a step with a branch below it and use “Turn into its own roadmap”.
                      </p>
                    </div>
                  ) : null}
                </div>
              ) : null}
            </Panel>

            <Panel
              position="bottom-center"
              className="rounded-full border border-gray-200 bg-white/90 px-3 py-1 text-[11px] text-slate-500 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/90 dark:text-zinc-400"
            >
              {canEdit
                ? 'Drag from a node edge to connect · drag nodes to move · Delete removes selection'
                : 'Scroll to zoom · drag to pan · click a node to read its notes'}
            </Panel>
          </ReactFlow>
        </div>

        {selectedNode && panelNode ? (
          <RoadmapOverlayPanel
            key={selectedNode.id}
            label={NODE_TYPE_LABELS[selectedNode.data.nodeType]}
            onClose={closePanel}
          >
            <RoadmapNodeInspector
              node={selectedNode}
              canEdit={canEdit}
              outgoingCount={outgoingCount}
              branchSize={branchSize}
              canExtract={
                !isDirty &&
                selectedNode.data.nodeType !== 'ROOT' &&
                branchSize + 1 >= MIN_NODES &&
                nodes.length - branchSize >= MIN_NODES
              }
              nodeCount={nodes.length}
              isDirty={isDirty}
              isExtracting={isExtracting}
              onChange={patchSelectedNode}
              onDelete={() => removeNode(selectedNode.id)}
              onExtract={handleExtract}
            />
          </RoadmapOverlayPanel>
        ) : null}
      </div>
    </div>
  )
}
