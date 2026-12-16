import { useMemo, useState } from 'react'

import { useAuth } from '../../../auth/AuthContext'
import { formatShortDate } from '../../../lib/formatDate'
import { canDeletePost, canEditPost } from '../postPermissions'
import type { ForumPostResponseDto } from '../types'
import { ReplyList } from './ReplyList'
import { AttachmentCount } from '../../../components/AttachmentCount'
import { AttachmentGallery } from './AttachmentGallery'
import { PostContent } from './PostContent'
import { RoadmapNodeLinks } from '../../roadmap/components/RoadmapNodeLinks'
import { RejectedEditNote } from '../../../components/RejectedEditNote'
import { UpvoteButton } from '../../../components/UpvoteButton'

interface PostCardProps {
  post: ForumPostResponseDto
  onDelete?: (postId: number) => void | Promise<void>
  onOpenPost?: (postId: number) => void
  onEditPost?: (postId: number) => void
  deleting?: boolean
}

export function PostCard({ post, onDelete, onOpenPost, onEditPost, deleting = false }: PostCardProps) {
  const { session, role } = useAuth()
  const canDelete = canDeletePost(post, session?.user.id, role)
  const canEdit = canEditPost(post, session?.user.id, role)
  const [isRepliesOpen, setIsRepliesOpen] = useState(false)

  const postedDate = post.createdAt ? formatShortDate(post.createdAt) : 'Unknown'
  const editedDate = post.editedAt ? formatShortDate(post.editedAt) : null

  const authorLabel = useMemo(() => {
    if (post.authorUsername) {
      return post.authorUsername
    }

    return post.authorId != null ? `User #${post.authorId}` : 'Unknown author'
  }, [post.authorId, post.authorUsername])

  return (
    <article className="rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm transition hover:shadow-md dark:border-zinc-800 dark:bg-zinc-950/80">
      <header className="flex items-start justify-between gap-4">
        <div className="min-w-0 space-y-1">
          <p className="text-xs text-(--muted) dark:text-[#aebbd0]">{authorLabel}</p>

          <div>
              <h2 className="text-2xl font-semibold tracking-tight text-(--ink) dark:text-[#f7f1e2]">
                {onOpenPost ? (
                  <button
                    type="button"
                    onClick={() => onOpenPost(post.id)}
                    className="cursor-pointer decoration-(--gold-500) underline-offset-4 hover:underline"
                  >
                    {post.title}
                  </button>
                ) : (
                  post.title
                )}
              </h2>
              {post.moderationStatus && post.moderationStatus !== 'APPROVED' ? (
                <div className="mt-1 flex items-center gap-2">
                  <span className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                    post.moderationStatus === 'PENDING'
                      ? 'bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-300'
                      : post.moderationStatus === 'NEEDS_FIXING'
                      ? 'bg-orange-50 text-orange-800 dark:bg-orange-900/40 dark:text-orange-300'
                      : 'bg-rose-100 text-rose-800 dark:bg-rose-900/40 dark:text-rose-300'
                  }`}>
                    {post.moderationStatus === 'PENDING'
                      ? 'Awaiting admin approval'
                      : post.moderationStatus === 'NEEDS_FIXING'
                      ? 'Needs fixing'
                      : post.moderationStatus === 'WITHDRAWN' ? 'Withdrawn' : 'Rejected'}
                  </span>
                </div>
              ) : null}
              <RejectedEditNote rejectedAt={post.editRejectedAt} note={post.editRejectionNote} dismissKey={`post:${post.id}`} className="[&>.zitouna-notice]:mt-3" />
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-2 text-xs font-semibold">
          {canEdit && onEditPost ? (
            <button
              type="button"
              onClick={() => onEditPost(post.id)}
              className="rounded-full border border-slate-200 px-2.5 py-1 text-slate-600 transition hover:border-(--gold-400) hover:text-(--gold-600) dark:border-zinc-700 dark:text-zinc-300 dark:hover:border-(--gold-500)/50 dark:hover:text-(--gold-400)"
            >
              Edit
            </button>
          ) : null}

          {onDelete && canDelete ? (
            <button
              type="button"
              className="rounded-full border border-rose-200 px-2.5 py-1 text-rose-600 transition hover:bg-rose-50 disabled:cursor-not-allowed disabled:opacity-60 dark:border-rose-900/70 dark:text-rose-300 dark:hover:bg-rose-950/40"
              onClick={() => onDelete(post.id)}
              disabled={deleting}
            >
              {deleting ? 'Deleting…' : 'Delete'}
            </button>
          ) : null}
        </div>
      </header>

          {onOpenPost ? (
            /* Preview mode — short excerpt like Reddit */
            <p className="line-clamp-4 text-sm leading-relaxed text-slate-600 dark:text-zinc-300">
              {post.content}
            </p>
          ) : (
            /* Full post mode */
            <>
              <PostContent key={`${post.id}:${post.content}`} content={post.content} />
              <AttachmentGallery attachments={post.attachments} postId={post.id} />
              <RoadmapNodeLinks links={post.links} heading="h3" className="mt-3" />
            </>
          )}

          <div className="mt-3 flex flex-wrap items-center gap-2">
            {post.tags.length > 0 ? (
              post.tags.map((tag) => (
                <span key={tag} className="tag-pill">#{tag}</span>
              ))
            ) : (
              <span className="text-sm text-slate-400 dark:text-zinc-500">No tags</span>
            )}
          </div>

          <footer className="mt-4 flex flex-wrap items-center gap-2 border-t border-(--line) pt-3 text-xs text-slate-500 dark:border-[rgba(221,181,91,.16)] dark:text-zinc-400">
            <span>{postedDate}</span>
            {editedDate && editedDate !== postedDate ? (
              <>
                <span aria-hidden="true">·</span>
                <span>edited {editedDate}</span>
              </>
            ) : null}
            {onOpenPost ? (
              <>
                <span aria-hidden="true">·</span>
                <span className="inline-flex items-center gap-1 font-medium text-(--gold-600) dark:text-(--gold-400)">
                  💬 {post.replyCount ?? 0} {post.replyCount === 1 ? 'reply' : 'replies'}
                </span>
                {post.attachments?.length ? (
                  <>
                    <span aria-hidden="true">·</span>
                    <AttachmentCount count={post.attachments.length} />
                  </>
                ) : null}
              </>
            ) : null}
            <UpvoteButton type="forum-post" id={post.id} upvotes={post.upvotes} upvoted={post.upvoted}
                          authorId={post.authorId} className="ml-auto" />
          </footer>
          {!onOpenPost && post.moderationStatus === 'APPROVED' && (
            <div className="mt-6 border-t border-gray-200 pt-4 dark:border-zinc-800">
              <button
                type="button"
                onClick={() => setIsRepliesOpen((current) => !current)}
                className="inline-flex items-center gap-2 rounded-full border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-700 transition hover:border-(--gold-400) hover:text-(--gold-600) dark:border-zinc-700 dark:text-zinc-200 dark:hover:border-(--gold-500)/50 dark:hover:text-(--gold-400)"
              >
                <span>{isRepliesOpen ? 'Hide replies' : 'Show replies'}</span>
              </button>
              {isRepliesOpen ? <ReplyList postId={post.id} /> : null}
            </div>
          )}
    </article>
  )
}

