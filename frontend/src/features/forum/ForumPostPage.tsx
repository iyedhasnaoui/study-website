import { useEffect, useState } from 'react'

import { BackLink } from '../../components/BackLink'
import { ModerationStatusNotice } from '../../components/ModerationStatusNotice'
import { YouTubeEmbeds } from '../../components/YouTubeEmbeds'
import { UpvoteButton } from '../../components/UpvoteButton'
import { useAuth } from '../../auth/AuthContext'
import { getApiErrorMessage } from '../../lib/apiClient'
import { getZitounaOrigin } from '../../lib/zitounaOrigin'
import { TAB_LABELS } from '../zitouna/ZitounaTabs'
import { getForumPostById } from './api/forumApi'
import { AttachmentGallery } from './components/AttachmentGallery'
import { PostContent } from './components/PostContent'
import { RoadmapNodeLinks } from '../roadmap/components/RoadmapNodeLinks'
import { ReplyList } from './components/ReplyList'
import { getForumHash } from './forumRoutes'
import { canEditPost } from './postPermissions'
import type { ForumPostResponseDto } from './types'
import './forum.css'

interface ForumPostPageProps {
  postId: number
  onBack: () => void
  onEdit?: (postId: number) => void
}

const dateFormatter = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'short',
})

const formatDateTime = (value: string | null): string => {
  if (!value) return 'Unknown'
  const parsed = new Date(value)
  return Number.isNaN(parsed.getTime()) ? value : dateFormatter.format(parsed)
}

export function ForumPostPage({ postId, onBack, onEdit }: ForumPostPageProps) {
  const { session, role } = useAuth()
  const [post, setPost] = useState<ForumPostResponseDto | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let isMounted = true

    const loadPost = async () => {
      setIsLoading(true)
      setError(null)
      try {
        const data = await getForumPostById(postId)
        if (isMounted) setPost(data)
      } catch (err) {
        if (isMounted) setError(getApiErrorMessage(err, 'Unable to load this post.'))
      } finally {
        if (isMounted) setIsLoading(false)
      }
    }

    void loadPost()
    return () => {
      isMounted = false
    }
  }, [postId])

  return (
    <main className="section-shell py-4">
      {!isLoading && !error && post ? (
        <div className="mb-4">
          <ModerationStatusNotice subject="post" dismissKey={`post:${post.id}`} version={post.updatedAt} status={post.moderationStatus} note={post.moderationNote}
                                  approvalNote={post.approvalNote} revision={post.pendingRevision}
                                  reviewer={role === 'ADMIN' && session?.user.id !== post.authorId}
                                  editRejectedAt={post.editRejectedAt} editRejectionNote={post.editRejectionNote} />
        </div>
      ) : null}
      <BackLink label={TAB_LABELS[getZitounaOrigin(getForumHash('post', postId), 'forum')]} onClick={onBack} />

      {error ? (
        <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
          {error}
        </div>
      ) : null}

      {!isLoading && !error && post ? (
        <article className="rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm transition hover:shadow-md dark:border-zinc-800 dark:bg-zinc-950/80">
          <div className="flex gap-6">
            {/* Left column — Author info */}
            <div className="flex shrink-0 flex-col items-center gap-2">
              <span className="flex h-14 w-14 items-center justify-center rounded-full bg-(--gold-500)/15 text-lg font-bold text-(--gold-600) dark:text-(--gold-400)">
                {post.authorUsername ? post.authorUsername.slice(0, 1).toUpperCase() : '?'}
              </span>
              <span className="text-sm font-medium text-slate-500 dark:text-zinc-400">
                {post.authorUsername ?? 'Unknown author'}
              </span>
            </div>

            {/* Right column — Post content */}
            <div className="min-w-0 flex-1 space-y-4">
              <div>
                <div className="flex items-start justify-between gap-4">
                  <h1 className="min-w-0 text-2xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
                    {post.title}
                  </h1>
                  {onEdit && canEditPost(post, session?.user.id, role) ? (
                    <button
                      type="button"
                      onClick={() => onEdit(post.id)}
                      className="shrink-0 rounded-full border border-slate-200 px-2.5 py-1 text-xs font-semibold text-slate-600 transition hover:border-(--gold-400) hover:text-(--gold-600) dark:border-zinc-700 dark:text-zinc-300 dark:hover:border-(--gold-500)/50 dark:hover:text-(--gold-400)"
                    >
                      Edit
                    </button>
                  ) : null}
                </div>
                <p className="mt-1 text-xs text-slate-500 dark:text-zinc-400">
                  Posted {formatDateTime(post.createdAt)}
                  {post.editedAt ? ` · Updated ${formatDateTime(post.editedAt)}` : ''}
                </p>
              </div>

              <PostContent key={`${post.id}:${post.content}`} content={post.content} />

              <YouTubeEmbeds text={post.content} />

              <AttachmentGallery attachments={post.attachments} postId={post.id} />

              <RoadmapNodeLinks links={post.links} heading="h2" />

              <div className="flex flex-wrap items-center gap-2">
                {post.tags.length > 0 ? (
                  post.tags.map((tag) => (
                    <span key={tag} className="tag-pill">#{tag}</span>
                  ))
                ) : (
                  <span className="text-sm text-slate-400 dark:text-zinc-500">No tags</span>
                )}
              </div>

              <UpvoteButton type="forum-post" id={post.id} upvotes={post.upvotes} upvoted={post.upvoted}
                            authorId={post.authorId} />
            </div>
          </div>

          {post.moderationStatus === 'APPROVED' && (
            <div className="mt-6 border-t border-gray-200 pt-4 dark:border-zinc-800">
              <ReplyList postId={post.id} />
            </div>
          )}
        </article>
      ) : null}
    </main>
  )
}
