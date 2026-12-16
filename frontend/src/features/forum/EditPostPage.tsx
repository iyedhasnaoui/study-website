import { useEffect, useState, type FormEvent } from 'react'

import { useAuth } from '../../auth/AuthContext'
import { BackLink } from '../../components/BackLink'
import { buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem } from '../../components/TagAutocomplete'
import { RejectedEditNote } from '../../components/RejectedEditNote'
import { getApiErrorMessage } from '../../lib/apiClient'
import { addPostAttachments, getForumPostById, keepPostAttachment, removePostAttachment, updatePost } from './api/forumApi'
import { CurrentAttachmentList } from './components/CurrentAttachmentList'
import { MediaComposer } from './components/MediaComposer'
import { PostLinksEditor } from './components/PostLinksEditor'
import { linkKey, toLinkInput } from '../roadmap/nodeLinks'
import type { RoadmapNodeLink } from '../roadmap/types'
import { canEditPost } from './postPermissions'
import { FORUM_POST_CONTENT_MAX_LENGTH, FORUM_POST_TITLE_MAX_LENGTH, type ForumAttachmentResponseDto, type ForumPostResponseDto } from './types'

interface EditPostPageProps {
    postId: number
    backLabel: string
    onBack: () => void
    onSaved: () => void
}

const linksKey = (links: RoadmapNodeLink[]) => links.map(linkKey).join('\n')
    + '\n' + links.map((link) => link.label ?? '').join('\n')

// Swapping institutions is a change too, so their order is part of the key
const tagKey = (tags: TagItem[]) => tags.map((tag) => tag.id).sort((a, b) => a - b).join(',')
    + '|' + tags.filter((tag) => tag.field === 'INSTITUTION').map((tag) => tag.id).join(',')

const inputClass = 'w-full rounded-xl border border-gray-200 bg-white px-4 py-3 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400) dark:focus:ring-(--gold-500)/20'

export function EditPostPage({ postId, backLabel, onBack, onSaved }: EditPostPageProps) {
    const { session, role } = useAuth()
    const [post, setPost] = useState<ForumPostResponseDto | null>(null)
    const [isLoading, setIsLoading] = useState(true)
    const [loadError, setLoadError] = useState<string | null>(null)

    useEffect(() => {
        let isMounted = true
        const load = async () => {
            setIsLoading(true)
            setLoadError(null)
            try {
                const data = await getForumPostById(postId)
                if (isMounted) setPost(data)
            } catch (error) {
                if (isMounted) setLoadError(getApiErrorMessage(error, 'Unable to load this post.'))
            } finally {
                if (isMounted) setIsLoading(false)
            }
        }
        void load()
        return () => { isMounted = false }
    }, [postId])

    const allowed = post ? canEditPost(post, session?.user.id, role) : false

    return (
        <main className="section-shell py-4">
            <BackLink label={backLabel} onClick={onBack} />

            <section className="mb-8 rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/80">
                <div className="space-y-2">
                    <p className="text-sm font-semibold uppercase tracking-[0.24em] text-(--gold-600) dark:text-(--gold-400)">
                        Forum
                    </p>
                    <h1 className="text-3xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
                        Edit post
                    </h1>
                    <p className="max-w-2xl text-sm text-slate-500 dark:text-zinc-400">
                        Changes to an approved post are reviewed by an administrator. The approved version stays public meanwhile.
                    </p>
                </div>
            </section>

            {loadError ? (
                <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                    {loadError}
                </p>
            ) : null}

            {!isLoading && post && !allowed ? (
                <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                    {post.moderationStatus === 'REJECTED' ? 'A rejected post can no longer be edited.' : 'You cannot edit this post.'}
                </p>
            ) : null}

            {post && allowed ? <EditPostForm key={post.id} post={post} onSaved={onSaved} onCancel={onBack} /> : null}
        </main>
    )
}

function EditPostForm({ post: loadedPost, onSaved, onCancel }: { post: ForumPostResponseDto; onSaved: () => void; onCancel: () => void }) {
    // What the server holds; each saved step replaces it, so a failure halfway shows what already went through.
    const [post, setPost] = useState(loadedPost)
    const initialTags = orderInstitutions(post.tagItems ?? [], post.institutionOrder)
    const [title, setTitle] = useState(post.title)
    const [content, setContent] = useState(post.content)
    const [tags, setTags] = useState<TagItem[]>(initialTags)
    const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    const [links, setLinks] = useState<RoadmapNodeLink[]>(post.links ?? [])
    // Files whose current state flips on save: removed if kept now, kept if their removal is pending.
    const [toggled, setToggled] = useState<Set<number>>(new Set())
    const [newFiles, setNewFiles] = useState<File[]>([])
    const [isSaving, setIsSaving] = useState(false)
    const [error, setError] = useState<string | null>(null)

    const attachments = post.attachments ?? []
    const isRemoving = (attachment: ForumAttachmentResponseDto) =>
        (attachment.revisionState === 'PENDING_REMOVE') !== toggled.has(attachment.id)
    const keptCount = attachments.filter((attachment) => !isRemoving(attachment)).length
    const toggle = (attachment: ForumAttachmentResponseDto) => setToggled((current) => {
        const next = new Set(current)
        if (next.has(attachment.id)) next.delete(attachment.id)
        else next.add(attachment.id)
        return next
    })

    const tagsChanged = tagProposals.length > 0 || tagKey(tags) !== tagKey(initialTags)
    const linksChanged = linksKey(links) !== linksKey(post.links ?? [])
    const textChanged = title.trim() !== post.title || content.trim() !== post.content || tagsChanged || linksChanged
    const filesChanged = toggled.size > 0 || newFiles.length > 0
    const hasChanges = textChanged || filesChanged
    const tagsInvalid = tagsChanged && (tagProblems.length > 0 || (tags.length === 0 && tagProposals.length === 0))

    const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        const nextTitle = title.trim()
        const nextContent = content.trim()
        if (!nextTitle) {
            setError('Post title cannot be empty.')
            return
        }
        if (!nextContent && keptCount + newFiles.length === 0) {
            setError('Keep some text or at least one media attachment.')
            return
        }
        if (keptCount + newFiles.length > 5) {
            setError('A post can have at most five files. Remove one before saving.')
            return
        }
        setIsSaving(true)
        setError(null)
        const changed = attachments.filter((attachment) => toggled.has(attachment.id))
        const keeps = changed.filter((attachment) => attachment.revisionState === 'PENDING_REMOVE')
        const removals = changed.filter((attachment) => attachment.revisionState !== 'PENDING_REMOVE')
        const doneToggle = (id: number) => setToggled((current) => {
            const next = new Set(current)
            next.delete(id)
            return next
        })
        const upload = async () => {
            if (newFiles.length === 0) return
            setPost(await addPostAttachments(post.id, newFiles))
            setNewFiles([])
        }
        const remove = async () => {
            for (const attachment of removals) {
                setPost(await removePostAttachment(post.id, attachment.id))
                doneToggle(attachment.id)
            }
        }
        try {
            for (const attachment of keeps) {
                setPost(await keepPostAttachment(post.id, attachment.id))
                doneToggle(attachment.id)
            }
            if (textChanged) {
                setPost(await updatePost(post.id, {
                    title: nextTitle,
                    content: nextContent,
                    // Sent only when changed, so an edit of the text keeps the tags exactly as they are.
                    ...(tagsChanged ? { tagSelection: buildTagSelection(tags, tagProposals) } : {}),
                    ...(linksChanged ? { links: links.map(toLinkInput) } : {}),
                }))
            }
            // Without text the post must never be left without a file, so new files go first then;
            // otherwise removals go first and free their place within the limit of five.
            if (nextContent) {
                await remove()
                await upload()
            } else {
                await upload()
                await remove()
            }
            onSaved()
        } catch (submissionError) {
            setError(getApiErrorMessage(submissionError, 'Unable to update post.'))
            setIsSaving(false)
        }
    }

    return (
        <section
            className="rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/80"
            aria-label="Edit post"
        >
            <RejectedEditNote rejectedAt={post.editRejectedAt} note={post.editRejectionNote} dismissKey={`post:${post.id}`} className="mb-4 [&>.zitouna-notice]:mt-0" />

            <form className="space-y-4" onSubmit={handleSubmit} noValidate>
                <label className="block space-y-2">
                    <span className="text-sm font-medium text-slate-700 dark:text-zinc-200">Title</span>
                    <input
                        type="text"
                        value={title}
                        onChange={(event) => setTitle(event.target.value)}
                        maxLength={FORUM_POST_TITLE_MAX_LENGTH}
                        className={inputClass}
                    />
                </label>

                <label className="block space-y-2">
                    <span className="text-sm font-medium text-slate-700 dark:text-zinc-200">Content</span>
                    <textarea
                        value={content}
                        onChange={(event) => setContent(event.target.value)}
                        rows={9}
                        maxLength={FORUM_POST_CONTENT_MAX_LENGTH}
                        className={`${inputClass} min-h-44`}
                    />
                </label>

                <TagAutocomplete
                    selectedTags={tags}
                    onChange={setTags}
                    proposals={tagProposals}
                    onProposalsChange={setTagProposals}
                    allowProposals
                    checkRules
                    onRuleProblemsChange={setTagProblems}
                    placeholder="Search tags (e.g. Computer Science)..."
                />

                <PostLinksEditor links={links} onChange={setLinks} tags={tags} postId={post.id} />

                <CurrentAttachmentList attachments={attachments} removing={isRemoving} onToggle={toggle} disabled={isSaving} />
                <MediaComposer files={newFiles} onFilesChange={setNewFiles} existingCount={keptCount} disabled={isSaving} />

                {error ? (
                    <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                        {error}
                    </p>
                ) : null}

                <div className="flex flex-wrap items-center justify-end gap-2 pt-2">
                    <button type="button" className="button button--ghost" onClick={onCancel} disabled={isSaving}>
                        Cancel
                    </button>
                    <button
                        type="submit"
                        className="button button--gold disabled:cursor-not-allowed disabled:opacity-60"
                        disabled={isSaving || !hasChanges || tagsInvalid}
                    >
                        {isSaving ? 'Saving…' : 'Save changes'}
                    </button>
                </div>
            </form>
        </section>
    )
}
