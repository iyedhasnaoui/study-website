import { useEffect, useState } from 'react'

import { useAuth } from '../../auth/AuthContext'
import DocumentViewer from '../../components/viewer/DocumentViewer'
import { getApiErrorMessage } from '../../lib/apiClient'
import { formatShortDate } from '../../lib/formatDate'
import { useFileAccess } from '../../lib/useFileAccess'
import { getForumPostById, getRepliesByPostId } from './api/forumApi'
import type { ForumAttachmentResponseDto, ForumPostResponseDto } from './types'
import '../zitouna/zitouna.css'

const formatBytes = (bytes: number) =>
  bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / (1024 * 1024)).toFixed(1)} MB`

/** Forum attachment page at #zitouna/forum/:postId/attachments/:attachmentId: the shared viewer with the file's details beside it. */
export default function AttachmentViewerPage({ postId, attachmentId, onBack }: { postId: number; attachmentId: number; onBack: () => void }) {
  const [post, setPost] = useState<ForumPostResponseDto | null>(null)
  const [attachment, setAttachment] = useState<ForumAttachmentResponseDto | null>(null)
  const [error, setError] = useState<string | null>(null)
  const { isReady, isAuthenticated } = useAuth()

  useEffect(() => {
    // Unapproved posts are only visible with a token, so wait until sign-in has been restored.
    if (!isReady) return
    let cancelled = false
    setPost(null)
    setAttachment(null)
    setError(null)
    const load = async () => {
      try {
        const loaded = await getForumPostById(postId)
        // The file may belong to the post or to one of its replies.
        let found = loaded.attachments.find((candidate) => candidate.id === attachmentId) ?? null
        if (!found) {
          const replies = await getRepliesByPostId(postId)
          found = replies.flatMap((reply) => reply.attachments).find((candidate) => candidate.id === attachmentId) ?? null
        }
        if (cancelled) return
        if (!found) throw new Error('This attachment could not be found.')
        setPost(loaded)
        setAttachment(found)
      } catch (reason) {
        if (!cancelled) setError(getApiErrorMessage(reason, 'This attachment could not be found.'))
      }
    }
    void load()
    return () => { cancelled = true }
  }, [postId, attachmentId, isReady, isAuthenticated])

  const isPdf = attachment?.type === 'PDF'
  const { access, error: accessError } = useFileAccess(isPdf ? `/api/forum/attachments/${attachmentId}/file-access` : null)

  if (error) return <main className="section-shell mt-4"><p className="empty-state">{error}</p></main>
  if (!post || !attachment) return <main className="section-shell mt-4"><p className="empty-state">Loading attachment…</p></main>

  const side = (
    <>
      <p className="eyebrow">{attachment.type}</p>
      <dl className="material-meta">
        <div><dt>File</dt><dd>{attachment.filename}</dd></div>
        <div><dt>Size</dt><dd>{formatBytes(attachment.sizeBytes)}</dd></div>
        {attachment.createdAt ? <div><dt>Uploaded</dt><dd>{formatShortDate(attachment.createdAt)}</dd></div> : null}
        <div><dt>Post</dt><dd>{post.title}</dd></div>
        {post.authorUsername ? <div><dt>Posted by</dt><dd>{post.authorUsername}</dd></div> : null}
      </dl>
    </>
  )

  return (
    <main className="section-shell viewer-page">
      <DocumentViewer
        fileUrl={isPdf ? access?.url ?? null : null}
        downloadUrl={access?.downloadUrl ?? null}
        downloadName={attachment.filename}
        title={attachment.filename}
        side={side}
        onBack={onBack}
        backLabel="← Back to post"
        notice={!isPdf ? 'Preview is available for PDF files only.' : accessError ?? 'Loading your file…'}
      />
    </main>
  )
}
