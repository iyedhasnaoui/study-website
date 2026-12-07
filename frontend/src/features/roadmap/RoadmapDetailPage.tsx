import { useCallback, useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
import { deleteRoadmap, extractErrorMessage, getRoadmapGraph } from './api/roadmapApi'
import { RoadmapGraphEditor } from './components/RoadmapGraphEditor'
import { RoadmapPreview } from './components/RoadmapPreview'
import { getRoadmapHash } from './roadmapRoutes'
import type { RoadmapGraphResponseDto } from './types'
import { formatDateTime } from './utils'

import './roadmap.css'

const UNSAVED_MESSAGE = 'You have unsaved changes. Leave this roadmap anyway?'

interface RoadmapDetailPageProps {
  roadmapId: number
  focusNodeId?: number | null
  /** The edit route; ignored for anyone who cannot edit. */
  isEditing?: boolean
  onBackToFeed: () => void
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
      <main className="mx-auto w-full max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
        <div className="rounded-2xl border border-dashed border-slate-200 bg-white/80 px-4 py-6 text-sm text-slate-500 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/60 dark:text-zinc-400">
          Loading roadmap…
        </div>
      </main>
    )
  }

  if (error || !graph) {
    return (
      <main className="mx-auto w-full max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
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

  return (
    <main className="mx-auto w-full max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <ModerationNotice status={graph.moderationStatus} note={graph.moderationNote} />
      <section className="mb-6 rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/80">
        <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
          <div className="space-y-2">
            <p className="text-sm font-semibold uppercase tracking-[0.24em] text-amber-600 dark:text-amber-300">
              Study Roadmaps
            </p>
            <h1 className="text-3xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
              {graph.title}
            </h1>
            <p className="max-w-3xl text-sm text-slate-500 dark:text-zinc-400">
              {graph.description || 'No description provided.'}
            </p>
          </div>

          <div className="flex shrink-0 items-center gap-4">
            <button
              type="button"
              onClick={leaveToFeed}
              className="inline-flex shrink-0 items-center justify-center rounded-full border border-slate-200 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 transition hover:border-amber-300 hover:text-amber-700 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-200 dark:hover:border-amber-500/50 dark:hover:text-amber-200"
            >
              Back to roadmaps
            </button>
            {showEditor ? (
              <button type="button" onClick={leaveToPreview} className="roadmap-link">
                View
              </button>
            ) : canEdit ? (
              <button
                type="button"
                onClick={() => { window.location.hash = getRoadmapHash({ name: 'edit', roadmapId }) }}
                className="button button--gold"
              >
                Edit
              </button>
            ) : null}
          </div>
        </div>

        <dl className="mt-5 grid grid-cols-2 gap-3 text-sm md:grid-cols-4">
          <Stat label="Author" value={graph.authorUsername ?? `User #${graph.authorId ?? '?'}`} />
          <Stat label="Nodes" value={String(graph.nodes.length)} />
          <Stat label="Connections" value={String(graph.edges.length)} />
          <Stat label="Updated" value={formatDateTime(graph.updatedAt)} />
        </dl>

        {graph.tags && graph.tags.length > 0 && (
          <div className="mt-4 flex flex-wrap gap-2">
            {graph.tags.map((tag) => (
              <span
                key={tag}
                className="rounded-full bg-slate-100 px-3 py-1 text-xs font-medium text-slate-700 dark:bg-zinc-800 dark:text-zinc-300"
              >
                {tag}
              </span>
            ))}
          </div>
        )}

        {isAdmin && (
          <div className="mt-4 flex justify-end">
            <button
              type="button"
              onClick={handleDelete}
              className="rounded-full border border-rose-200 bg-rose-50 px-4 py-2 text-sm font-semibold text-rose-700 transition hover:bg-rose-100 dark:border-rose-900/50 dark:bg-rose-950/40 dark:text-rose-200 dark:hover:bg-rose-900/40"
            >
              Delete roadmap
            </button>
          </div>
        )}
      </section>

      {showEditor ? (
        <RoadmapGraphEditor
          roadmapId={roadmapId}
          graph={graph}
          canEdit={canEdit}
          focusNodeId={focusNodeId}
          onDirtyChange={setIsDirty}
          onSave={setGraph}
        />
      ) : (
        <RoadmapPreview key={focusNodeId ?? 'all'} graph={graph} focusNodeId={focusNodeId} />
      )}
    </main>
  )
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-xl bg-slate-50 p-3 dark:bg-zinc-900/60">
      <dt className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-zinc-400">
        {label}
      </dt>
      <dd className="mt-1 font-semibold text-slate-900 dark:text-zinc-100">{value}</dd>
    </div>
  )
}
