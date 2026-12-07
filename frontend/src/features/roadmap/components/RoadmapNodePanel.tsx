import { MarkdownViewer } from './MarkdownViewer'
import { NODE_TYPE_LABELS, type RoadmapFlowNodeData } from './RoadmapFlowNode'

interface RoadmapNodePanelProps {
  data: RoadmapFlowNodeData
  onClose: () => void
}

/** Read-only details of the node picked in the preview. */
export function RoadmapNodePanel({ data, onClose }: RoadmapNodePanelProps) {
  const { title, description, content, nodeType, linkedRoadmapId } = data

  return (
    <aside className="roadmap-card flex flex-col gap-4 overflow-y-auto p-6">
      <div className="flex items-center justify-between gap-4">
        <p className="eyebrow">{NODE_TYPE_LABELS[nodeType]}</p>
        <button type="button" onClick={onClose} className="roadmap-link">
          Close
        </button>
      </div>

      <h3 className="roadmap-panel__title">{title}</h3>

      {description ? <p className="roadmap-muted text-sm">{description}</p> : null}

      {linkedRoadmapId ? (
        <a href={`#roadmaps/${linkedRoadmapId}`} className="roadmap-link self-start">
          Open its own roadmap
        </a>
      ) : null}

      {content?.trim() ? (
        <MarkdownViewer content={content} />
      ) : (
        <p className="roadmap-muted text-sm">No notes for this step yet.</p>
      )}
    </aside>
  )
}
