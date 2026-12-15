import { useState } from 'react'
import { formatShortDate } from '../lib/formatDate'
import { NoticeBar } from './NoticeBar'
import type { NoticeTone } from './NoticeBar'

const CLOSED_PREFIX = 'zitouna-notice-closed:'

const wasClosed = (storageKey?: string): boolean => {
  if (!storageKey) return false
  try { return window.localStorage.getItem(CLOSED_PREFIX + storageKey) === '1' } catch { return false }
}

/**
 * A notice the reader can close for good: with a `storageKey` (what the notice is about and which note), the choice
 * is remembered in this browser. A new note has a new key, so it shows again.
 */
export function DismissibleNotice({ tone, shell = false, storageKey, children }: {
  tone: NoticeTone
  shell?: boolean
  storageKey?: string
  children: React.ReactNode
}) {
  const [closed, setClosed] = useState(() => wasClosed(storageKey))
  if (closed) return null
  const close = () => {
    setClosed(true)
    if (!storageKey) return
    try { window.localStorage.setItem(CLOSED_PREFIX + storageKey, '1') } catch { /* private mode: closed for this visit only */ }
  }
  return <NoticeBar tone={tone} shell={shell} onDismiss={close}>{children}</NoticeBar>
}

/**
 * Tells an author that their last edit was rejected and discarded, in the rose notice bar. The API sends these
 * fields only to the author, and clears them with their next edit.
 */
export function RejectedEditNote({ rejectedAt, note, shell = false, dismissKey, className = '' }: {
  rejectedAt?: string | null
  note?: string | null
  shell?: boolean
  /** What the note is about (e.g. "post:12"); lets a closed note stay closed. */
  dismissKey?: string
  /** Spacing around the bar (the bar itself has a 20px top margin). */
  className?: string
}) {
  if (!rejectedAt) return null
  return (
    <div className={className}>
      <DismissibleNotice key={`${rejectedAt}:${note}`} tone="rejected" shell={shell}
                         storageKey={dismissKey ? `${dismissKey}:edit-rejected:${rejectedAt}:${note ?? ''}` : undefined}>
        <strong>Your last edit was rejected on {formatShortDate(rejectedAt)}.</strong>{' '}
        {note ? `Administrator's note: “${note}” ` : ''}
        Readers see the published version.
      </DismissibleNotice>
    </div>
  )
}
