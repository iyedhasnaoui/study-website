import { useCallback, useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
import { BackLink } from '../../components/BackLink'
import { RejectedEditNote } from '../../components/RejectedEditNote'
import { NodeCount } from '../../components/NodeCount'
import { ClampedText } from '../zitouna/components/ClampedText'
import { YouTubeEmbeds } from '../../components/YouTubeEmbeds'
import { extractYouTubeIds } from '../../lib/youtube'
import { formatShortDate } from '../../lib/formatDate'
import { getZitounaOrigin } from '../../lib/zitounaOrigin'
import { TAB_LABELS } from '../zitouna/ZitounaTabs'
import { deleteRoadmap, extractErrorMessage, getRoadmapGraph } from './api/roadmapApi'
import { EditRoadmapDetailsForm } from './components/EditRoadmapDetailsForm'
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
                            revision = false,
                            reviewer = false,
                          }: {
  status?: 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN' | null
  note?: string | null
  /** The status belongs to the author's edit of an approved roadmap, which readers do not see yet. */
  revision?: boolean
  /** An administrator looking at someone else's submission. */
  reviewer?: boolean
}) {
  if (!status || status === 'APPROVED') return null

  if (status === 'WITHDRAWN') {
    return <p className="mb-6">Withdrawn from review. Edit and save the roadmap to submit it again.</p>
  }

  if (status === 'PENDING' && reviewer) {
    return (
        <div className="mb-6 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-800 dark:border-amber-900/50 dark:bg-amber-950/40 dark:text-amber-200">
          <strong className="font-semibold">Pending review:</strong> {revision
            ? 'You are looking at an edit of an approved roadmap. Readers still see the approved version.'
            : 'This roadmap is not published yet. Decide on it from the Admin queue.'}
        </div>
    )
  }

  if (status === 'PENDING') {
    return (
        <div className="mb-6 rounded-2xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-800 dark:border-amber-900/50 dark:bg-amber-950/40 dark:text-amber-200">
          <strong className="font-semibold">Awaiting admin approval:</strong> {revision
            ? 'Your changes are in the moderation queue. Readers see the approved version until they are approved.'
            : 'This roadmap is currently in the moderation queue and is only visible to its author and administrators.'}
        </div>
    )
  }

  if (status === 'NEEDS_FIXING') {
    return (
        <div className="mb-6 rounded-2xl border border-sky-200 bg-sky-50 p-4 text-sm text-sky-800 dark:border-sky-900/50 dark:bg-sky-950/40 dark:text-sky-200">
          <strong className="font-semibold">Action required (Needs fixing):</strong> {revision
            ? 'An administrator requested changes to your edit. Readers see the approved version.'
            : 'An administrator requested changes before this roadmap can be published.'}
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
  const [isEditingDetails, setIsEditingDetails] = useState(false)

  useEffect(() => {
    let isMounted = true

    const load = async () => {
      setIsLoading(true)
      setError(null)
      setIsEditingDetails(false)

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

  const backLabel = TAB_LABELS[getZitounaOrigin(getRoadmapHash({ name: 'detail', roadmapId }), 'roadmaps')]

  if (isLoading) {
    return (
      <main className="section-shell py-4">
        <BackLink label={backLabel} onClick={onBackToFeed} />
        <div className="rounded-2xl border border-dashed border-slate-200 bg-white/80 px-4 py-6 text-sm text-slate-500 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/60 dark:text-zinc-400">
          Loading roadmap…
        </div>
      </main>
    )
  }

  if (error || !graph) {
    return (
      <main className="section-shell py-4">
        <BackLink label={backLabel} onClick={onBackToFeed} />
        <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
          {error ?? 'Roadmap not found.'}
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
  const editDetailsButton = canEdit ? (
    <button
      type="button"
      onClick={() => setIsEditingDetails((open) => !open)}
      aria-expanded={isEditingDetails}
      aria-label="Edit description and tags"
      title="Edit description and tags"
      className="roadmap-icon-button -my-2"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.8"
           strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
        <path d="M4 20h4L19 9l-4-4L4 16v4zM13.5 6.5l4 4" />
      </svg>
    </button>
  ) : null
  const detailsForm = canEdit && isEditingDetails ? (
    <EditRoadmapDetailsForm
      graph={graph}
      onCancel={() => setIsEditingDetails(false)}
      onSaved={(updated) => {
        // Nodes and edges stay the same objects, so an open editor keeps its unsaved changes.
        setGraph((current) => current && {
          ...current,
          description: updated.description,
          tags: updated.tags,
          tagItems: updated.tagItems,
          updatedAt: updated.updatedAt,
          moderationStatus: updated.moderationStatus,
          moderationNote: updated.moderationNote,
          pendingRevision: updated.pendingRevision,
          editRejectedAt: updated.editRejectedAt,
          editRejectionNote: updated.editRejectionNote,
        })
        setIsEditingDetails(false)
      }}
    />
  ) : null
  // The meta line, tags and details pencil, shared by the preview header and the editor's top bar.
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
      {editDetailsButton}
    </>
  )

  return (
    <main className="roadmap-page section-shell py-4">
      <BackLink label={backLabel} onClick={leaveToFeed} />
      <ModerationNotice status={graph.moderationStatus} note={graph.moderationNote} revision={graph.pendingRevision}
                        reviewer={isAdmin && session?.user.id !== graph.authorId} />
      <RejectedEditNote rejectedAt={graph.editRejectedAt} note={graph.editRejectionNote} className="mb-4" />

      {showEditor ? (
        <>
          {detailsForm}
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
                  <button type="button" onClick={leaveToPreview} className="roadmap-link">
                    View
                  </button>
                  {deleteLink}
                </div>
              </div>
            }
          />
        </>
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

              {canEdit || deleteLink ? (
                <div className="flex shrink-0 flex-wrap items-center gap-4">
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
              ) : null}
            </div>

            <div className="mt-2 flex flex-wrap items-center gap-4">{details}</div>
          </header>

          {detailsForm}

          <RoadmapPreview key={focusNodeId ?? 'all'} graph={graph} focusNodeId={focusNodeId} />
        </>
      )}
    </main>
  )
}
