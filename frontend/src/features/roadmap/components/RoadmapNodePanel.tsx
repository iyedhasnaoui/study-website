import { YouTubeEmbeds } from '../../../components/YouTubeEmbeds'
import { MarkdownViewer } from './MarkdownViewer'
import type { RoadmapFlowNodeData } from './RoadmapFlowNode'
import { getRoadmapHash } from '../roadmapRoutes'
import { RoadmapNodeLinks } from './RoadmapNodeLinks'
import { RoadmapNodeVouches } from './RoadmapNodeVouches'

/**
 * Read-only details of the node picked in the preview. With `vouchRoadmapId` signed-in contributors can
 * vouch for the step ("I did this step").
 */
export function RoadmapNodePanel({ data, vouchRoadmapId, roadmapAuthorId }: {
  data: RoadmapFlowNodeData
  vouchRoadmapId?: number
  /** The author gets no vouch controls here: they edit "Vouched by" in edit mode. */
  roadmapAuthorId?: number | null
}) {
  const { title, description, content, linkedRoadmapId, links, vouches, dbId } = data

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

      <RoadmapNodeLinks links={links} />

      <RoadmapNodeVouches roadmapId={vouchRoadmapId} nodeId={dbId} vouches={vouches} roadmapAuthorId={roadmapAuthorId} />

      <YouTubeEmbeds text={`${description ?? ''}\n${content ?? ''}`} />
    </div>
  )
}
