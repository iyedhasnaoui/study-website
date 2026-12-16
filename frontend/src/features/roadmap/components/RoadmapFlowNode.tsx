import { memo } from 'react'
import { Handle, Position, type NodeProps } from '@xyflow/react'

import type { RoadmapNodeLink, RoadmapNodeType, RoadmapNodeVouch } from '../types'
import { getRoadmapHash } from '../roadmapRoutes'

import '../roadmap.css'

export interface RoadmapFlowNodeData extends Record<string, unknown> {
  dbId: number | null
  title: string
  description: string | null
  content: string | null
  nodeType: RoadmapNodeType
  gate: boolean
  linkedRoadmapId: number | null
  /** Links to site content and web pages (shown in the panel, not on the card). */
  links?: RoadmapNodeLink[]
  /** People confirming the step; managed through their own endpoints, never part of a graph save. */
  vouches?: RoadmapNodeVouch[]
}

export const TYPE_STYLES: Record<RoadmapNodeType, string> = {
  ROOT: 'roadmap-node--root',
  PRIMARY: 'roadmap-node--primary',
  SECONDARY: 'roadmap-node--secondary',
  OPTIONAL: 'roadmap-node--optional',
  NOTE: 'roadmap-node--note',
}

const HANDLE_CLASS = 'h-2.5! w-2.5! opacity-60 transition hover:opacity-100'

export const NODE_TYPE_LABELS: Record<RoadmapNodeType, string> = {
  ROOT: 'Main topic',
  PRIMARY: 'Core step',
  SECONDARY: 'Sub step',
  OPTIONAL: 'Optional',
  NOTE: 'Note',
}

function RoadmapFlowNodeComponent({ data, selected }: NodeProps) {
  const { title, content, nodeType, gate, linkedRoadmapId } = data as RoadmapFlowNodeData
  const isNote = nodeType === 'NOTE'
  const hasContent = Boolean(content && content.trim())

  return (
    <div
      className={[
        'roadmap-node relative flex min-h-10 w-40 flex-col items-center justify-center rounded-xl border-2 px-2 py-1 text-center',
        TYPE_STYLES[nodeType] ?? TYPE_STYLES.PRIMARY,
        selected ? 'is-selected' : '',
      ].join(' ')}
    >
      {/* A dot on every side, so a connection can be dragged whichever way the graph flows.
          Which dot is grabbed does not set the arrow's direction — the editor derives that from
          the drag itself — and the floating edge re-attaches to the nearest sides as nodes move. */}
      <Handle id="top" type="target" position={Position.Top} className={HANDLE_CLASS} />
      <Handle id="left" type="target" position={Position.Left} className={HANDLE_CLASS} />

      <p className={isNote ? 'text-sm leading-snug' : 'text-sm font-bold leading-snug'}>{title}</p>

      {gate ? (
        <span className="roadmap-pill mt-1 px-2 text-[9px] font-bold uppercase tracking-wide">
          gate
        </span>
      ) : null}

      {linkedRoadmapId ? (
        <a
          href={getRoadmapHash({ name: 'detail', roadmapId: linkedRoadmapId })}
          onClick={(event) => event.stopPropagation()}
          className="mt-1 block text-[10px] font-semibold underline underline-offset-2 opacity-80 hover:opacity-100"
        >
          open its own roadmap
        </a>
      ) : null}

      {hasContent && !isNote ? (
        <span
          className="roadmap-pill absolute -right-1.5 -top-1.5 flex h-4 w-4 items-center justify-center text-[9px] font-bold"
          title="This node has notes"
        >
          i
        </span>
      ) : null}

      <Handle id="right" type="source" position={Position.Right} className={HANDLE_CLASS} />
      <Handle id="bottom" type="source" position={Position.Bottom} className={HANDLE_CLASS} />
    </div>
  )
}

export const RoadmapFlowNode = memo(RoadmapFlowNodeComponent)
