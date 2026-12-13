import { YouTubeEmbeds } from '../../../components/YouTubeEmbeds'
import { MarkdownViewer } from './MarkdownViewer'
import type { RoadmapFlowNodeData } from './RoadmapFlowNode'
import { getRoadmapHash } from '../roadmapRoutes'

/** Read-only details of the node picked in the preview. */
export function RoadmapNodePanel({ data }: { data: RoadmapFlowNodeData }) {
  const { title, description, content, linkedRoadmapId } = data

  return (
    <div className="flex flex-col gap-2">
      <h3 className="roadmap-panel__title">{title}</h3>

      {description ? <p className="roadmap-muted text-sm">{description}</p> : null}

      {linkedRoadmapId ? (
        <a href={getRoadmapHash({ name: 'detail', roadmapId: linkedRoadmapId })} className="roadmap-link self-start">
          Open its own roadmap
        </a>
      ) : null}

      {content?.trim() ? (
        <MarkdownViewer content={content} />
      ) : (
        <p className="roadmap-muted text-sm">No notes for this step yet.</p>
      )}

      <YouTubeEmbeds text={`${description ?? ''}\n${content ?? ''}`} />
    </div>
  )
}
