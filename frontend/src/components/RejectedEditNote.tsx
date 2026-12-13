import { formatShortDate } from '../lib/formatDate'

/**
 * Tells an author that their last edit was rejected and discarded. The API sends these fields only to
 * the author, and clears them with their next edit.
 */
export function RejectedEditNote({ rejectedAt, note, className = '' }: {
  rejectedAt?: string | null
  note?: string | null
  className?: string
}) {
  if (!rejectedAt) return null
  return (
    <p role="status" className={`text-xs leading-5 text-(--muted) dark:text-[#aebbd0] ${className}`}>
      <strong className="font-semibold text-(--ink) dark:text-[#f7f1e2]">
        Your last edit was rejected on {formatShortDate(rejectedAt)}.
      </strong>{' '}
      {note ? <>Administrator's note: “{note}” </> : null}
      Readers see the published version.
    </p>
  )
}
