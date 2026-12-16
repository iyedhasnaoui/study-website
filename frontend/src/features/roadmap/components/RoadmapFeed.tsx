import { useEffect, useState } from 'react'

import { useAuth } from '../../../auth/AuthContext'
import { UpvoteButton } from '../../../components/UpvoteButton'
import { NodeCount } from '../../../components/NodeCount'
import { formatShortDate } from '../../../lib/formatDate'
import { deleteRoadmap, getRoadmaps } from '../api/roadmapApi'
import type { RoadmapResponseDto } from '../types'
import { getRoadmapHash } from '../roadmapRoutes'

const getErrorMessage = (error: unknown): string =>
    error instanceof Error ? error.message : 'Unable to load roadmaps.'

export interface RoadmapFeedProps {
  reloadKey?: number
  searchFilter?: string
  tagIds?: number[]
  onSelectRoadmap?: (roadmapId: number) => void
  page?: number
  size?: number
  onTotalPages?: (totalPages: number) => void
}

export function RoadmapFeed({ reloadKey = 0, searchFilter, tagIds, onSelectRoadmap, page, size, onTotalPages }: RoadmapFeedProps = {}) {
  const { session, isAdmin, isReady } = useAuth()
  const [roadmaps, setRoadmaps] = useState<RoadmapResponseDto[]>([])
  const [isLoading, setIsLoading] = useState(true)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const [deletingRoadmapId, setDeletingRoadmapId] = useState<number | null>(null)
  const [loadedViewer, setLoadedViewer] = useState<string | null>(null)
  const viewer = JSON.stringify([session?.user.id ?? null, session?.user.role ?? null, isAdmin])
  const loading = !isReady || isLoading || loadedViewer !== viewer

  const usePagination = page !== undefined && size !== undefined

  useEffect(() => {
    if (!isReady) return
    let isMounted = true

    const loadRoadmaps = async () => {
      setIsLoading(true)
      setLoadError(null)
      setDeleteError(null)

      try {
        const response = await getRoadmaps({
          query: searchFilter,
          tags: tagIds,
          page: usePagination ? page : undefined,
          size: usePagination ? size : undefined,
        })
        if (isMounted) {
          if (usePagination && 'content' in response) {
            setRoadmaps(response.content)
            onTotalPages?.(response.totalPages)
          } else {
            setRoadmaps(response as RoadmapResponseDto[])
            onTotalPages?.(0)
          }
          setLoadedViewer(viewer)
        }
      } catch (error) {
        if (isMounted) {
          setLoadError(getErrorMessage(error))
          setLoadedViewer(viewer)
        }
      } finally {
        if (isMounted) {
          setIsLoading(false)
        }
      }
    }

    void loadRoadmaps()

    return () => {
      isMounted = false
    }
  }, [reloadKey, searchFilter, tagIds, isReady, viewer, page, size, usePagination, onTotalPages])

  const handleOpen = (roadmapId: number) => {
    if (onSelectRoadmap) {
      onSelectRoadmap(roadmapId)
    } else {
      window.location.hash = getRoadmapHash({ name: 'detail', roadmapId })
    }
  }

  const handleDelete = async (roadmapId: number) => {
    if (!window.confirm('Are you sure you want to delete this roadmap?')) return

    setDeletingRoadmapId(roadmapId)
    setDeleteError(null)

    try {
      await deleteRoadmap(roadmapId)
      setRoadmaps((current) => current.filter((roadmap) => roadmap.id !== roadmapId))
    } catch (error) {
      setDeleteError(getErrorMessage(error))
    } finally {
      setDeletingRoadmapId(null)
    }
  }

  return (
      <section className="space-y-5" aria-labelledby="roadmap-feed-heading">
        {/*<div className="flex items-start justify-between gap-4">*/}
        {/*  <div>*/}
        {/*    <h2 id="roadmap-feed-heading" className="text-2xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">*/}
        {/*      Available roadmaps*/}
        {/*    </h2>*/}
        {/*    <p className="mt-1 text-sm text-slate-500 dark:text-zinc-400">*/}
        {/*      Open a roadmap to explore its graph and drill into each step.*/}
        {/*    </p>*/}
        {/*  </div>*/}
        {/*</div>*/}

        {!loading && loadError ? (
            <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
              {loadError}
            </div>
        ) : null}

        {!loading && !loadError && deleteError ? (
            <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
              {deleteError}
            </div>
        ) : null}

        {!loading && !loadError && roadmaps.length === 0 ? (
            <div className="rounded-2xl border border-dashed border-slate-200 bg-white/80 px-4 py-8 text-sm text-slate-500 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/60 dark:text-zinc-400">
              <strong className="block text-base font-semibold text-slate-900 dark:text-zinc-100">No roadmaps yet.</strong>
              <span className="mt-1 block">Create the first learning path.</span>
            </div>
        ) : null}

        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-2" aria-live="polite">
          {!loading && !loadError && roadmaps.map((roadmap) => {
            const nodeCount = roadmap.nodes.length
            const isOwner = Boolean(session && session.user.id === roadmap.authorId)
            const status = roadmap.moderationStatus

            return (
                <article
                    key={roadmap.id}
                    onClick={() => handleOpen(roadmap.id)}
                    className="flex cursor-pointer flex-col rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm transition hover:-translate-y-1 hover:shadow-md dark:border-zinc-800 dark:bg-zinc-950/80"
                >
                  <div className="space-y-2">
                    <h3 className="text-xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
                      {roadmap.title}
                    </h3>

                    {/* Status Badges for Non-Approved Content */}
                    {status && status !== 'APPROVED' ? (
                        <div>
                          {status === 'PENDING' ? (
                              <span className="inline-flex items-center rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/40 dark:text-amber-300">
                        Awaiting admin approval
                      </span>
                          ) : status === 'NEEDS_FIXING' ? (
                              <span className="inline-flex items-center rounded-full bg-orange-50 px-2.5 py-0.5 text-xs font-medium text-orange-800 dark:bg-orange-900/40 dark:text-orange-300">
                        Needs fixing
                      </span>
                          ) : status === 'WITHDRAWN' ? (
                              <span className="tag-pill">Withdrawn</span>
                          ) : status === 'REJECTED' ? (
                              <span className="inline-flex items-center rounded-full bg-rose-100 px-2.5 py-0.5 text-xs font-medium text-rose-800 dark:bg-rose-900/40 dark:text-rose-300">
                        Rejected
                      </span>
                          ) : null}
                        </div>
                    ) : null}

                    <p className="text-sm leading-6 text-slate-600 dark:text-zinc-300">
                      {roadmap.description || 'No description provided.'}
                    </p>
                  </div>

                  <p className="mt-3 flex flex-wrap items-center gap-2 text-xs text-(--muted) dark:text-[#aebbd0]">
                    <span>{roadmap.authorUsername ?? (roadmap.authorId != null ? `User #${roadmap.authorId}` : 'Unknown')}</span>
                    <span aria-hidden="true">·</span>
                    <NodeCount count={nodeCount} />
                    {roadmap.updatedAt ? (
                      <>
                        <span aria-hidden="true">·</span>
                        <span>Updated {formatShortDate(roadmap.updatedAt)}</span>
                      </>
                    ) : null}
                  </p>

                  {roadmap.tags && roadmap.tags.length > 0 && (
                    <div className="tag-row">
                      {roadmap.tags.map((tag) => (
                        <span key={tag} onClick={(event) => event.stopPropagation()}>#{tag}</span>
                      ))}
                    </div>
                  )}

                  <div className="mt-auto flex items-center justify-between gap-4 pt-5">
                    {/* No handler: the click bubbles to the card, which opens the roadmap. */}
                    <button type="button" className="button button--gold">
                      View roadmap
                    </button>

                    <div className="flex items-center gap-4">
                    <UpvoteButton type="roadmap" id={roadmap.id} upvotes={roadmap.upvotes} upvoted={roadmap.upvoted}
                                  authorId={roadmap.authorId} />
                    {/* Delete button available to the author and admins */}
                    {(isOwner || isAdmin) ? (
                        <div className="text-xs font-bold" onClick={(event) => event.stopPropagation()}>
                          <button
                              type="button"
                              onClick={() => handleDelete(roadmap.id)}
                              disabled={deletingRoadmapId === roadmap.id}
                              className="text-(--muted) underline underline-offset-4 hover:text-rose-600 disabled:cursor-not-allowed disabled:opacity-60 dark:text-[#aebbd0] dark:hover:text-rose-300"
                          >
                            {deletingRoadmapId === roadmap.id ? 'Deleting…' : 'Delete'}
                          </button>
                        </div>
                    ) : null}
                    </div>
                  </div>
                </article>
            )
          })}
        </div>
      </section>
  )
}