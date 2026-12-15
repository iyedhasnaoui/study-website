import {useEffect, useState} from 'react'
import {extractErrorMessage, getRoadmapGraph} from '../../roadmap/api/roadmapApi'
import {RoadmapPreview} from '../../roadmap/components/RoadmapPreview'
import type {RoadmapGraphResponseDto} from '../../roadmap/types'

/** Read-only graph of a roadmap awaiting review. Admins are served the pending revision by the API. */
export default function QueueRoadmapPreview({roadmapId}: {roadmapId: number}) {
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
                Graph · {graph.nodes.length} nodes
            </div>
            <div className="flex">
                <RoadmapPreview graph={graph} />
            </div>
        </div>
    )
}
