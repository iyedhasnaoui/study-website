import type {ReactNode} from 'react'
import {formatShortDate} from '../lib/formatDate'
import type {NoticeTone} from './NoticeBar'
import {DismissibleNotice, RejectedEditNote} from './RejectedEditNote'

type Status = 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN'

/**
 * What an author (or an administrator looking at someone's submission) is told on the detail page: the status or the
 * administrator's latest note, in the notice bar colour of the matching status tag. Only one notice shows at a time,
 * the latest, so outdated ones don't stack; each can be closed.
 */
export function ModerationStatusNotice({subject, status, note, approvalNote, revision = false, reviewer = false,
                                           editRejectedAt, editRejectionNote, deletionRejectedAt, deletionRejectionNote,
                                           dismissKey, version, shell = false}: {
    /** What this page shows, as a lower-case noun: "post", "material" or "roadmap". */
    subject: string
    status?: Status | null
    note?: string | null
    /** The note written when an administrator accepted it. */
    approvalNote?: string | null
    /** The status is the author's edit of approved content; readers still see the approved version. */
    revision?: boolean
    /** An administrator looking at someone else's submission. */
    reviewer?: boolean
    editRejectedAt?: string | null
    editRejectionNote?: string | null
    deletionRejectedAt?: string | null
    deletionRejectionNote?: string | null
    /** What this page is about (e.g. "material:7"); a closed notice then stays closed in this browser. */
    dismissKey?: string
    /** Changes whenever the submission does (e.g. its updated time), so a new status shows again after being closed. */
    version?: string | null
    shell?: boolean
}) {
    const readers = revision ? ' Readers see the approved version.' : ''
    const show = (tone: NoticeTone, key: string, content: ReactNode) => (
        <DismissibleNotice key={key} tone={tone} shell={shell} storageKey={dismissKey ? `${dismissKey}:${version ?? ''}:${key}` : undefined}>{content}</DismissibleNotice>
    )

    // The status of the submission comes first: it is always the newest thing that happened.
    if (status === 'PENDING') {
        return show('pending', 'pending:' + revision + reviewer, <>
            <strong>{reviewer ? 'Pending review.' : 'Awaiting admin approval.'}</strong>{' '}
            {reviewer
                ? (revision ? `This is an edit of an approved ${subject}.${readers}` : `This ${subject} is not published yet.`)
                : (revision ? `Your changes are in the admin queue.${readers}`
                    : `Only you and administrators can see this ${subject} until it is accepted.`)}
        </>)
    }
    if (status === 'NEEDS_FIXING') {
        return show('fixing', `fixing:${note}`, <>
            <strong>Needs fixing.</strong> {note || 'An administrator asked for changes.'}{readers}
        </>)
    }
    if (status === 'REJECTED') {
        return show('rejected', `rejected:${note}`, <>
            <strong>Rejected.</strong> {note ? `${note} ` : ''}This {subject} is not published.
        </>)
    }
    if (status === 'WITHDRAWN') {
        return show('neutral', 'withdrawn', <>
            <strong>Withdrawn from review.</strong> Edit and save it to submit it again.
        </>)
    }

    // Otherwise the most recent decision on an approved submission.
    const deletionAt = deletionRejectedAt ? Date.parse(deletionRejectedAt) : NaN
    const editAt = editRejectedAt ? Date.parse(editRejectedAt) : NaN
    if (!Number.isNaN(deletionAt) && (Number.isNaN(editAt) || deletionAt >= editAt)) {
        return show('rejected', `deletion:${deletionRejectedAt}:${deletionRejectionNote}`, <>
            <strong>Your deletion request was rejected on {formatShortDate(deletionRejectedAt!)}.</strong>{' '}
            {deletionRejectionNote ? `Administrator's note: “${deletionRejectionNote}” ` : ''}
            The {subject} stays published.
        </>)
    }
    if (editRejectedAt) {
        return <RejectedEditNote rejectedAt={editRejectedAt} note={editRejectionNote} shell={shell} dismissKey={dismissKey} />
    }
    if (status === 'APPROVED' && approvalNote) {
        return show('done', `approved:${approvalNote}`, <><strong>Accepted.</strong> {approvalNote}</>)
    }
    return null
}
