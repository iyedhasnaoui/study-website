import {useEffect, useState} from 'react'
import {extractErrorMessage, getRoadmapGraph} from '../../roadmap/api/roadmapApi'
import {RoadmapPreview} from '../../roadmap/components/RoadmapPreview'
import type {RoadmapGraphResponseDto} from '../../roadmap/types'
import type {GraphHighlight} from '../graphDiff'

/**
 * Read-only graph of a roadmap awaiting review. Admins are served the pending revision by the API.
 * For an edit, `highlight` marks the steps it adds or changes.
 */
export default function QueueRoadmapPreview({roadmapId, highlight}: {roadmapId: number; highlight?: GraphHighlight}) {
    const [graph, setGraph] = useState<RoadmapGraphResponseDto | null>(null)
    const [error, setError] = useState<string | null>(null)

    useEffect(() => {
        let active = true
        setGraph(null)
        setError(null)
        getRoadmapGraph(roadmapId)
            .then((response) => { if (active) setGraph(response) })
            .catch((err) => { if (active) setError(extractErrorMessage(err, 'Unable to load the roadmap graph.')) })
        return () => { active = false }
    }, [roadmapId])

    if (error) return <p className="form-error">{error}</p>
    if (!graph) return null
    return (
        <div className="min-w-0">
            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">
                {highlight ? 'Pending graph' : 'Graph'} · {graph.nodes.length} nodes
            </div>
            {highlight && highlight.added.length + highlight.changed.length > 0 ? (
                <p className="review-graph-legend">
                    <span className="review-graph-legend__item review-graph-legend__item--added">New step</span>
                    <span className="review-graph-legend__item review-graph-legend__item--changed">Changed step</span>
                </p>
            ) : null}
            <div className="flex">
                <RoadmapPreview graph={graph} highlight={highlight} />
            </div>
        </div>
    )
}
