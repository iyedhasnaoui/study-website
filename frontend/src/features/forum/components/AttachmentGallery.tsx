import { useFileAccess } from '../../../lib/useFileAccess'
import { getForumAttachmentHash } from '../forumRoutes'
import type { ForumAttachmentResponseDto } from '../types'

interface AttachmentGalleryProps {
  attachments?: ForumAttachmentResponseDto[] | null
  /** The post the attachments belong to (also for reply attachments); PDFs open in the viewer on its route. */
  postId?: number | null
  compact?: boolean
}

const formatBytes = (bytes: number) => {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

const pendingNote = (attachment: ForumAttachmentResponseDto) =>
  attachment.revisionState === 'PENDING_ADD' ? ' · Awaiting approval' : ''

/** Audio and video play from a short-lived signed link; the API only issues one to signed-in users. */
function AttachmentMedia({ attachment }: { attachment: ForumAttachmentResponseDto }) {
  const { access, error } = useFileAccess(`/api/forum/attachments/${attachment.id}/file-access`)
  const source = access?.url
  const notice = error ?? (source ? null : 'Loading…')

  if (attachment.type === 'AUDIO') {
    return (
      <figure className="attachment-card attachment-card--audio">
        <figcaption><span>Voice / audio</span><strong>{attachment.filename}</strong></figcaption>
        {source ? <audio controls preload="metadata" src={source}>Your browser cannot play this audio.</audio> : <small>{notice}</small>}
        <small>{formatBytes(attachment.sizeBytes)}{pendingNote(attachment)}</small>
      </figure>
    )
  }
  return (
    <figure className="attachment-card attachment-card--video">
      {source ? <video controls preload="metadata" src={source}>Your browser cannot play this video.</video> : <small>{notice}</small>}
      <figcaption><strong>{attachment.filename}</strong><small>{formatBytes(attachment.sizeBytes)}{pendingNote(attachment)}</small></figcaption>
    </figure>
  )
}

export function AttachmentGallery({ attachments, postId, compact = false }: AttachmentGalleryProps) {
  // The author sees the post as their edit under review leaves it: files it removes are hidden.
  const shown = attachments?.filter((attachment) => attachment.revisionState !== 'PENDING_REMOVE') ?? []
  if (!shown.length) return null

  return (
    <div className={`attachment-gallery ${compact ? 'attachment-gallery--compact' : ''}`}>
      {shown.map((attachment) => {
        if (attachment.type === 'AUDIO' || attachment.type === 'VIDEO') {
          return <AttachmentMedia key={attachment.id} attachment={attachment} />
        }
        return (
          <a className="attachment-card attachment-card--pdf" key={attachment.id}
             href={postId ? getForumAttachmentHash(postId, attachment.id) : undefined}>
            <span className="attachment-card__pdf-icon">PDF</span>
            <span><strong>{attachment.filename}</strong><small>{formatBytes(attachment.sizeBytes)}{pendingNote(attachment)} · Open document →</small></span>
          </a>
        )
      })}
    </div>
  )
}
