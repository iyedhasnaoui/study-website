import { useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
import { BackLink } from '../../components/BackLink'
import { MembersContributeNote } from '../../components/MembersContributeNote'
import { CreateRoadmapForm } from './components/CreateRoadmapForm'
import { RoadmapDetailPage } from './RoadmapDetailPage'
import { getRoadmapHash, getRoadmapRouteFromHash, type RoadmapRoute } from './roadmapRoutes'

export interface RoadmapPageProps {
  onBackToFeed: () => void
  onUnsavedChange?: (hasUnsavedChanges: boolean) => void
}

export function RoadmapPage({ onBackToFeed, onUnsavedChange }: RoadmapPageProps) {
  const { canContribute } = useAuth()
  const [route, setRoute] = useState<RoadmapRoute | null>(() => getRoadmapRouteFromHash(window.location.hash))

  useEffect(() => {
    const onHashChange = () => setRoute(getRoadmapRouteFromHash(window.location.hash))
    window.addEventListener('hashchange', onHashChange)
    return () => window.removeEventListener('hashchange', onHashChange)
  }, [])

  const navigate = (next: RoadmapRoute) => {
    const nextHash = getRoadmapHash(next)
    if (window.location.hash !== nextHash) window.location.hash = nextHash
    setRoute(next)
  }

  // The hash has left the roadmap pages; App is about to render something else.
  if (!route) return null

  if (route.name === 'detail' || route.name === 'node' || route.name === 'edit') {
    const roadmapId = route.roadmapId

    return (
      <RoadmapDetailPage
        key={roadmapId}
        roadmapId={roadmapId}
        focusNodeId={route.name === 'node' ? route.nodeId : null}
        isEditing={route.name === 'edit'}
        onBackToFeed={onBackToFeed}
        onUnsavedChange={onUnsavedChange}
      />
    )
  }

  return (
    <main className="section-shell py-4">
      <BackLink label="Roadmaps" onClick={onBackToFeed} />
      {canContribute ? (
        <CreateRoadmapForm
          onCreated={(roadmapId) => navigate({ name: 'edit', roadmapId })}
        />
      ) : (
        <MembersContributeNote>
          Ask an administrator for contributor access to publish your own roadmap.
        </MembersContributeNote>
      )}
    </main>
  )
}
