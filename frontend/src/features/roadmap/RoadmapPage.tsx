import { useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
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
    <main className="mx-auto w-full max-w-3xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="mb-6">
        <button
          type="button"
          onClick={onBackToFeed}
          className="text-sm font-semibold text-amber-600 hover:text-amber-700 dark:text-amber-400"
        >
          ← Back to feed
        </button>
      </div>
      {canContribute ? (
        <CreateRoadmapForm
          onCreated={(roadmapId) => navigate({ name: 'edit', roadmapId })}
        />
      ) : (
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 dark:border-amber-900/50 dark:bg-amber-950/20">
          <p className="text-xs font-semibold uppercase tracking-[0.2em] text-amber-700 dark:text-amber-300">Members contribute</p>
          <p className="mt-2 text-sm leading-6 text-slate-600 dark:text-zinc-300">
            Ask an administrator for contributor access to publish your own roadmap.
          </p>
        </div>
      )}
    </main>
  )
}
