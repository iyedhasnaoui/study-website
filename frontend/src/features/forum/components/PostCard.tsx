import { useEffect, useMemo, useState } from 'react'

import { useAuth } from '../../../auth/AuthContext'
import { getApiErrorMessage } from '../../../lib/apiClient'
import { formatShortDate } from '../../../lib/formatDate'
import { updatePost } from '../api/forumApi'
import type { ForumPostResponseDto, ForumPostUpdateDto } from '../types'
import { ReplyList } from './ReplyList'
import { AttachmentCount } from '../../../components/AttachmentCount'
import { AttachmentGallery } from './AttachmentGallery'
import { PostContent } from './PostContent'
import { RejectedEditNote } from '../../../components/RejectedEditNote'
import { buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem } from '../../../components/TagAutocomplete'

interface PostCardProps {
  post: ForumPostResponseDto
  onDelete?: (postId: number) => void | Promise<void>
  onUpdated?: (post: ForumPostResponseDto) => void
  onOpenPost?: (postId: number) => void
  deleting?: boolean
}

const POST_TITLE_MAX_LENGTH = 150
const POST_CONTENT_MAX_LENGTH = 10000

export function PostCard({ post, onDelete, onUpdated, onOpenPost, deleting = false }: PostCardProps) {
  const { session, role } = useAuth()
  const isAuthor = session?.user.id === post.authorId
  const canDelete = role === 'ADMIN' || (role === 'CONTRIBUTOR' && isAuthor)
  const canEdit = post.moderationStatus !== 'REJECTED'
    && (canDelete || (role === 'VIEWER' && isAuthor))
  const [isEditing, setIsEditing] = useState(false)
  const [isSaving, setIsSaving] = useState(false)
  const [isRepliesOpen, setIsRepliesOpen] = useState(false)
  const [draft, setDraft] = useState<ForumPostUpdateDto>({
    title: post.title,
    content: post.content,
  })
  const [submitted, setSubmitted] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [draftTags, setDraftTags] = useState<TagItem[]>(() => orderInstitutions(post.tagItems ?? [], post.institutionOrder))
  const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
  const [tagProblems, setTagProblems] = useState<string[]>([])

  // Swapping institutions is a change too, so their order is part of the key
  const tagKey = (tags: TagItem[]) => tags.map((tag) => tag.id).sort((a, b) => a - b).join(',')
    + '|' + tags.filter((tag) => tag.field === 'INSTITUTION').map((tag) => tag.id).join(',')
  const tagsChanged = tagProposals.length > 0
    || tagKey(draftTags) !== tagKey(orderInstitutions(post.tagItems ?? [], post.institutionOrder))
  const hasChanges = draft.title?.trim() !== post.title || draft.content?.trim() !== post.content || tagsChanged

  useEffect(() => {
    setDraft({
      title: post.title,
      content: post.content,
    })
    setIsEditing(false)
    setSubmitted(false)
    setError(null)
  }, [post.content, post.id, post.title, canEdit, session?.user.id])

  const postedDate = post.createdAt ? formatShortDate(post.createdAt) : 'Unknown'
  const editedDate = post.editedAt ? formatShortDate(post.editedAt) : null

  const authorLabel = useMemo(() => {
    if (post.authorUsername) {
      return post.authorUsername
    }

    return post.authorId != null ? `User #${post.authorId}` : 'Unknown author'
  }, [post.authorId, post.authorUsername])

  const resetTags = () => {
    setDraftTags(post.tagItems ?? [])
    setTagProposals([])
  }

  const handleStartEditing = () => {
    setDraft({
      title: post.title,
      content: post.content,
    })
    resetTags()
    setError(null)
    setIsEditing(true)
  }

  const handleCancelEditing = () => {
    setDraft({
      title: post.title,
      content: post.content,
    })
    resetTags()
    setError(null)
    setIsEditing(false)
  }

  const handleSave = async () => {
    if (!canEdit) return
    const nextTitle = draft.title?.trim() ?? ''
    const nextContent = draft.content?.trim() ?? ''

    if (!nextTitle) {
      setError('Post title cannot be empty.')
      return
    }

    if (!nextContent && !post.attachments?.length) {
      setError('Keep some text or at least one media attachment.')
      return
    }

    setIsSaving(true)
    setError(null)

    try {
      const saved = await updatePost(post.id, {
        title: nextTitle,
        content: nextContent,
        // Sent only when changed, so an edit of the text keeps the tags exactly as they are.
        ...(tagsChanged ? { tagSelection: buildTagSelection(draftTags, tagProposals) } : {}),
      })

      onUpdated?.(saved)
      setSubmitted(true)
      setIsEditing(false)
    } catch (submissionError) {
      setError(getApiErrorMessage(submissionError, 'Unable to update post.'))
    } finally {
      setIsSaving(false)
    }
  }

  return (
    <article className="rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm transition hover:shadow-md dark:border-zinc-800 dark:bg-zinc-950/80">
      <header className="flex items-start justify-between gap-4">
        <div className="min-w-0 space-y-1">
          <p className="text-xs text-(--muted) dark:text-[#aebbd0]">{authorLabel}</p>

          {isEditing ? (
            <div className="space-y-3 pt-1">
              <label className="block space-y-2">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-zinc-400">
                  Title
                </span>
                <input
                  type="text"
                  value={draft.title ?? ''}
                  onChange={(event) => setDraft((current) => ({ ...current, title: event.target.value }))}
                  maxLength={POST_TITLE_MAX_LENGTH}
                  className="w-full rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400) dark:focus:ring-(--gold-500)/20"
                />
              </label>

              <label className="block space-y-2">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-zinc-400">
                  Content
                </span>
                <textarea
                  value={draft.content ?? ''}
                  onChange={(event) => setDraft((current) => ({ ...current, content: event.target.value }))}
                  rows={8}
                  maxLength={POST_CONTENT_MAX_LENGTH}
                  className="min-h-40 w-full rounded-xl border border-gray-200 bg-white px-4 py-3 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400) dark:focus:ring-(--gold-500)/20"
                />
              </label>

              <TagAutocomplete
                selectedTags={draftTags}
                onChange={setDraftTags}
                proposals={tagProposals}
                onProposalsChange={setTagProposals}
                allowProposals
                checkRules
                onRuleProblemsChange={setTagProblems}
                placeholder="Search tags (e.g. Computer Science)..."
              />

              {error ? (
                <p className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                  {error}
                </p>
              ) : null}

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={handleCancelEditing}
                  className="rounded-full border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-700 transition hover:bg-slate-50 dark:border-zinc-700 dark:text-zinc-200 dark:hover:bg-zinc-900"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={handleSave}
                  disabled={isSaving || !hasChanges || (tagsChanged && (tagProblems.length > 0 || (draftTags.length === 0 && tagProposals.length === 0)))}
                  className="button button--gold disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {isSaving ? 'Saving…' : 'Save changes'}
                </button>
              </div>
            </div>
          ) : (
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
                  {post.moderationNote ? (
                    <span className="text-xs text-slate-500 dark:text-zinc-400">{post.moderationNote}</span>
                  ) : null}
                </div>
              ) : null}
              <RejectedEditNote rejectedAt={post.editRejectedAt} note={post.editRejectionNote} className="mt-1" />
            </div>
          )}
        </div>

        <div className="flex shrink-0 items-center gap-2 text-xs font-semibold">
          {!isEditing && canEdit ? (
            <button
              type="button"
              onClick={handleStartEditing}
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
              disabled={deleting || isSaving}
            >
              {deleting ? 'Deleting…' : 'Delete'}
            </button>
          ) : null}
        </div>
      </header>

      {submitted ? <p role="status" className="mt-3 text-sm">Changes submitted for admin approval. The approved version remains public.</p> : null}
      {!isEditing ? (
        <>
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
        </>
      ) : null}
    </article>
  )
}

