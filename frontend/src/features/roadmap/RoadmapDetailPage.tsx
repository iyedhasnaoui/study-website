import { useCallback, useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
import { NodeCount } from '../../components/NodeCount'
import { ClampedText } from '../zitouna/components/ClampedText'
import { YouTubeEmbeds } from '../../components/YouTubeEmbeds'
import { extractYouTubeIds } from '../../lib/youtube'
import { formatShortDate } from '../../lib/formatDate'
import { deleteRoadmap, extractErrorMessage, getRoadmapGraph } from './api/roadmapApi'
import { RoadmapGraphEditor } from './components/RoadmapGraphEditor'
import { RoadmapPreview } from './components/RoadmapPreview'
import { getRoadmapHash, UNSAVED_MESSAGE } from './roadmapRoutes'
import type { RoadmapGraphResponseDto } from './types'

import './roadmap.css'

interface RoadmapDetailPageProps {
  roadmapId: number
  focusNodeId?: number | null
  /** The edit route; ignored for anyone who cannot edit. */
  isEditing?: boolean
  onBackToFeed: () => void
  /** Lets controls outside this page ask before leaving unsaved changes. */
  onUnsavedChange?: (hasUnsavedChanges: boolean) => void
}

function ModerationNotice({
                            status,
                            note,
                          }: {
  status?: 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | null
  note?: string | null
}) {
  if (!status || status === 'APPROVED') return null

  if (status === 'PENDING') {
    return (
        <div className="mb-6 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-800 dark:border-amber-900/50 dark:bg-amber-950/40 dark:text-amber-200">
          <strong className="font-semibold">Awaiting admin approval:</strong> This roadmap is currently in the moderation queue and is only visible to its author and administrators.
        </div>
    )
  }

  if (status === 'NEEDS_FIXING') {
    return (
        <div className="mb-6 rounded-2xl border border-sky-200 bg-sky-50 p-4 text-sm text-sky-800 dark:border-sky-900/50 dark:bg-sky-950/40 dark:text-sky-200">
          <strong className="font-semibold">Action required (Needs fixing):</strong> An administrator requested changes before this roadmap can be published.
          {note ? <p className="mt-1 font-mono text-xs">{note}</p> : null}
        </div>
    )
  }

  if (status === 'REJECTED') {
    return (
        <div className="mb-6 rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800 dark:border-rose-900/50 dark:bg-rose-950/40 dark:text-rose-200">
          <strong className="font-semibold">Roadmap rejected:</strong> This roadmap was rejected by an administrator and is not publicly visible.
          {note ? <p className="mt-1 font-mono text-xs">{note}</p> : null}
        </div>
    )
  }

  return null
}

export function RoadmapDetailPage({
  roadmapId,
  focusNodeId,
  isEditing = false,
  onBackToFeed,
  onUnsavedChange,
}: RoadmapDetailPageProps) {
  const { session, isAdmin } = useAuth()
  const [graph, setGraph] = useState<RoadmapGraphResponseDto | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [isDirty, setIsDirty] = useState(false)

  useEffect(() => {
    let isMounted = true

    const load = async () => {
      setIsLoading(true)
      setError(null)

      try {
        const response = await getRoadmapGraph(roadmapId)
        if (isMounted) setGraph(response)
      } catch (loadError) {
        if (isMounted) setError(extractErrorMessage(loadError, 'Unable to load roadmap.'))
      } finally {
        if (isMounted) setIsLoading(false)
      }
    }

    void load()

    return () => {
      isMounted = false
    }
  }, [roadmapId])

  // Only a mounted editor can hold unsaved changes.
  const hasUnsavedChanges = isEditing && isDirty

  useEffect(() => {
    onUnsavedChange?.(hasUnsavedChanges)
    return () => onUnsavedChange?.(false)
  }, [hasUnsavedChanges, onUnsavedChange])

  const leaveToFeed = useCallback(() => {
    if (hasUnsavedChanges && !window.confirm(UNSAVED_MESSAGE)) return
    onBackToFeed()
  }, [hasUnsavedChanges, onBackToFeed])

  const leaveToPreview = useCallback(() => {
    if (hasUnsavedChanges && !window.confirm(UNSAVED_MESSAGE)) return
    window.location.hash = getRoadmapHash({ name: 'detail', roadmapId })
  }, [hasUnsavedChanges, roadmapId])

  const handleDelete = useCallback(async () => {
    if (!window.confirm('Are you sure you want to delete this roadmap? This action cannot be undone.')) return
    try {
      await deleteRoadmap(roadmapId)
      onBackToFeed()
    } catch (err) {
      alert(extractErrorMessage(err, 'Failed to delete roadmap.'))
    }
  }, [roadmapId, onBackToFeed])

  if (isLoading) {
    return (
      <main className="section-shell py-4">
        <div className="rounded-2xl border border-dashed border-slate-200 bg-white/80 px-4 py-6 text-sm text-slate-500 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/60 dark:text-zinc-400">
          Loading roadmap…
        </div>
      </main>
    )
  }

  if (error || !graph) {
    return (
      <main className="section-shell py-4">
        <div className="space-y-4">
          <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
            {error ?? 'Roadmap not found.'}
          </div>
          <button
            type="button"
            onClick={onBackToFeed}
            className="rounded-full border border-slate-200 bg-white px-4 py-2 text-sm font-semibold text-slate-700 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-200"
          >
            Back to roadmaps
          </button>
        </div>
      </main>
    )
  }

  const canEdit = Boolean(session && session.user.id === graph.authorId && graph.moderationStatus !== 'REJECTED')
  const showEditor = isEditing && canEdit
  const deleteLink = isAdmin ? (
    <button type="button" onClick={handleDelete} className="roadmap-link roadmap-link--muted">
      Delete roadmap
    </button>
  ) : null
  const backLink = (
    <button type="button" onClick={leaveToFeed} className="roadmap-link">
      ← Roadmaps
    </button>
  )
  // The meta line and tags, shared by the preview header and the editor's top bar.
  const details = (
    <>
      <p className="roadmap-muted flex flex-wrap items-center gap-2 text-xs">
        <span>{graph.authorUsername ?? `User #${graph.authorId ?? '?'}`}</span>
        <span aria-hidden="true">·</span>
        <NodeCount count={graph.nodes.length} />
        <span aria-hidden="true">·</span>
        <span>{graph.edges.length} {graph.edges.length === 1 ? 'connection' : 'connections'}</span>
        {graph.updatedAt ? (
          <>
            <span aria-hidden="true">·</span>
            <span>Updated {formatShortDate(graph.updatedAt)}</span>
          </>
        ) : null}
      </p>

      {graph.tags && graph.tags.length > 0 && (
        <div className="flex flex-wrap gap-2">
          {graph.tags.map((tag) => (
            <span key={tag} className="tag-pill">#{tag}</span>
          ))}
        </div>
      )}
    </>
  )

  return (
    <main className="roadmap-page section-shell py-4">
      <ModerationNotice status={graph.moderationStatus} note={graph.moderationNote} />

      {showEditor ? (
        <RoadmapGraphEditor
          roadmapId={roadmapId}
          graph={graph}
          canEdit={canEdit}
          focusNodeId={focusNodeId}
          onDirtyChange={setIsDirty}
          onSave={setGraph}
          topBar={
            <div className="flex flex-wrap items-center gap-4">
              <div className="materials-heading">
                <h2>{graph.title}</h2>
              </div>
              {details}
              <div className="ml-auto flex flex-wrap items-center gap-4">
                {backLink}
                <button type="button" onClick={leaveToPreview} className="roadmap-link">
                  View
                </button>
                {deleteLink}
              </div>
            </div>
          }
        />
      ) : (
        <>
          <header className="mb-4">
            <div className="materials-heading materials-heading--compact">
              <div className="min-w-0 flex-1">
                <p className="eyebrow">Study Roadmaps</p>
                <h2>{graph.title}</h2>
                <div className="roadmap-muted max-w-170 text-sm">
                  <ClampedText
                    text={graph.description || 'No description provided.'}
                    lines={1}
                    extra={extractYouTubeIds(graph.description ?? '').length > 0
                      ? <YouTubeEmbeds text={graph.description ?? ''} className="mt-2" />
                      : null}
                  />
                </div>
              </div>

              <div className="flex shrink-0 flex-wrap items-center gap-4">
                {backLink}
                {canEdit ? (
                  <button
                    type="button"
                    onClick={() => { window.location.hash = getRoadmapHash({ name: 'edit', roadmapId }) }}
                    className="button button--gold"
                  >
                    Edit
                  </button>
                ) : null}
                {deleteLink}
              </div>
            </div>

            <div className="mt-2 flex flex-wrap items-center gap-4">{details}</div>
          </header>

          <RoadmapPreview key={focusNodeId ?? 'all'} graph={graph} focusNodeId={focusNodeId} />
        </>
      )}
    </main>
  )
}
