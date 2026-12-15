import { memo } from 'react'
import { Handle, Position, type NodeProps } from '@xyflow/react'

import { getRoadmapHash } from '../roadmapRoutes'
import { TYPE_STYLES } from '../components/RoadmapFlowNode'
import type { OliveFlowNode } from './oliveGraph'

import '../roadmap.css'

/** A step on the olive tree: the classic card, rounder, with its subtitle and the tree's markers. */
/** Dots shown in the editor only: drag from one card to another to grow a branch. */
const HANDLE_CLASS = 'h-2.5! w-2.5! opacity-60 transition hover:opacity-100'

function OliveNodeComponent({ data, selected, isConnectable }: NodeProps<OliveFlowNode>) {
  const { title, description, content, nodeType, gate, linkedRoadmapId, olive } = data
  const isNote = nodeType === 'NOTE'
  const isSub = nodeType === 'SECONDARY'
  const hasContent = Boolean(content && content.trim())

  return (
    <div
      className={[
        'roadmap-node olive-node relative flex flex-col items-center justify-center rounded-2xl border-2 px-3 text-center',
        isSub ? 'min-h-10 py-1.5' : 'min-h-12 py-2',
        // Width matches OLIVE_CARD_WIDTH / OLIVE_SIDE_WIDTH, which the layout reserves room for.
        olive.role === 'side' ? 'w-30' : 'w-40',
        isNote ? 'olive-node--note' : '',
        TYPE_STYLES[nodeType] ?? TYPE_STYLES.PRIMARY,
        selected ? 'is-selected' : '',
      ].join(' ')}
    >
      {/* Edges compute their own ends. In the editor the dots start a new connection: the card a drag
          starts on is the step the new branch grows from, whichever dot is grabbed. */}
      <Handle type="target" position={Position.Bottom} isConnectable={isConnectable} className={isConnectable ? HANDLE_CLASS : undefined} />

      {olive.merge ? <span className="olive-knot olive-knot--merge" aria-hidden="true" /> : null}
      {olive.gateKnot ? (
        <span className="olive-knot olive-knot--gate" aria-hidden="true">
          <span className="olive-knot__label">gate</span>
        </span>
      ) : null}
      {nodeType === 'OPTIONAL' ? <span className="olive-fruit" aria-hidden="true"><i /><i /></span> : null}

      <p className={isNote ? 'flex items-center gap-1.5 text-xs leading-snug' : isSub ? 'text-[13px] font-bold leading-snug' : 'text-sm font-bold leading-snug'}>
        {isNote ? (
          <svg viewBox="0 0 16 16" width="12" height="12" className="olive-leaf-icon flex-none" aria-hidden="true" focusable="false">
            <path d="M2 14C2 7 7 2 14 2c0 7-5 12-12 12Z M2 14 9 7" />
          </svg>
        ) : null}
        <span className="line-clamp-3" title={title}>{title}</span>
      </p>

      {description && !isNote ? (
        <p className="mt-0.5 line-clamp-2 text-[11px] leading-snug opacity-80">{description}</p>
      ) : null}

      {gate ? (
        olive.gateKnot ? (
          <span className="sr-only">Gate</span>
        ) : (
          <span className="roadmap-pill mt-1 px-2 text-[11px] font-bold uppercase tracking-wide">gate</span>
        )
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

      <Handle type="source" position={Position.Top} isConnectable={isConnectable} className={isConnectable ? HANDLE_CLASS : undefined} />
    </div>
  )
}

export const OliveNode = memo(OliveNodeComponent)
