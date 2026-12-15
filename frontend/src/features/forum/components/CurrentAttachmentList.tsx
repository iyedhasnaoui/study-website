import type { ForumAttachmentResponseDto } from '../types'

interface CurrentAttachmentListProps {
  attachments: ForumAttachmentResponseDto[]
  /** Files that will be removed when the edit is saved (or approved). */
  removing: (attachment: ForumAttachmentResponseDto) => boolean
  onToggle: (attachment: ForumAttachmentResponseDto) => void
  disabled?: boolean
}

const formatBytes = (bytes: number) => {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

const KIND_LABELS = { PDF: 'PDF', AUDIO: 'Audio', VIDEO: 'Video' } as const

/** The files a post already has, each with Remove or Keep; nothing changes until the form is saved. */
export function CurrentAttachmentList({ attachments, removing, onToggle, disabled = false }: CurrentAttachmentListProps) {
  if (attachments.length === 0) return null

  return (
    <section className="media-composer" aria-label="Current files">
      <div className="media-composer__heading">
        <div>
          <strong>Current files</strong>
          <span>Removed files stay public until an administrator approves the edit</span>
        </div>
      </div>
      <ul className="media-composer__files media-composer__files--current">
        {attachments.map((attachment) => {
          const removed = removing(attachment)
          const kind = KIND_LABELS[attachment.type] ?? 'Media'
          return (
            <li key={attachment.id} className={removed ? 'is-removing' : undefined}>
              <span className={`media-composer__type media-composer__type--${kind.toLowerCase()}`}>{kind}</span>
              <span className="media-composer__file-name" title={attachment.filename}>{attachment.filename}</span>
              {removed ? (
                <span className="media-composer__file-state">Will be removed</span>
              ) : attachment.revisionState === 'PENDING_ADD' ? (
                <span className="media-composer__file-state">Awaiting approval</span>
              ) : null}
              <span className="media-composer__file-size">{formatBytes(attachment.sizeBytes)}</span>
              <button
                type="button"
                className="media-composer__file-action"
                onClick={() => onToggle(attachment)}
                disabled={disabled}
                aria-label={`${removed ? 'Keep' : 'Remove'} ${attachment.filename}`}
              >
                {removed ? 'Keep' : 'Remove'}
              </button>
            </li>
          )
        })}
      </ul>
    </section>
  )
}
