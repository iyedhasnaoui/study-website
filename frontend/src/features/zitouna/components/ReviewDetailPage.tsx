import {useRef, useState} from 'react'
import {BackLink} from '../../../components/BackLink'
import {useAuth} from '../../../auth/AuthContext'
import {formatShortDate} from '../../../lib/formatDate'
import {TAB_LABELS} from '../ZitounaTabs'
import type {ModerationQueueItem} from '../types'
import {QueueEditForm} from './QueueEditForm'
import {QueueItemDetails} from './QueueItemDetails'
import {queueAreaLabels, queueStatusLabel} from './QueueRow'

export type ModerationDecision = 'approve' | 'reject' | 'needs-fixing' | 'withdraw'

const NOTE_MAX = 2000

/** Full review of one queue entry (#zitouna/admin/<AREA>/<id>): details, files, note and decisions. */
export function ReviewDetailPage({item, loading, onBack, onModerate, onEdit}: {
    item: ModerationQueueItem | undefined
    loading: boolean
    onBack: () => void
    onModerate: (item: ModerationQueueItem, decision: ModerationDecision, note: string) => Promise<void>
    onEdit: (item: ModerationQueueItem, payload: Record<string, unknown>) => Promise<void>
}) {
    const {session} = useAuth()
    const [editing, setEditing] = useState(false)
    const [note, setNote] = useState('')
    const [noteError, setNoteError] = useState<string | null>(null)
    const [busy, setBusy] = useState(false)
    const noteRef = useRef<HTMLTextAreaElement>(null)

    if (!item) {
        return (
            <section className="section-shell review-page">
                <BackLink label={TAB_LABELS.admin} onClick={onBack}/>
                {loading ? null : <p className="empty-state">This submission is no longer awaiting review.</p>}
            </section>
        )
    }

    const viewerId = session?.user.id
    const submitterId = item.details.revisionSubmittedById ?? item.authorId
    const submittedByMe = viewerId != null && viewerId === submitterId
    // For a vouch, authorId is the member vouching; the roadmap's author doesn't decide on it either.
    const ownedByMe = viewerId != null && viewerId === item.authorId
    const isVouch = item.area === 'VOUCH'
    const ownsRoadmap = isVouch && viewerId != null && viewerId === item.details.roadmapAuthorId
    const canDecide = !submittedByMe && !ownedByMe && !ownsRoadmap
    const isEdit = Boolean(item.details.reviewKind)
    const isDeletion = Boolean(item.details.deletionRequest)
    const tagProblem = item.details.tagProblem ? String(item.details.tagProblem) : null
    const meta = [
        item.authorUsername || 'Unknown author',
        item.submittedAt ? `Submitted ${formatShortDate(item.submittedAt)}` : null,
        queueStatusLabel(item.status),
    ].filter(Boolean).join(' · ')

    const decide = async (decision: ModerationDecision) => {
        const trimmed = note.trim()
        if (decision === 'needs-fixing' && !trimmed) {
            setNoteError('Write what the author needs to fix before sending it back.')
            noteRef.current?.focus()
            return
        }
        if (decision === 'withdraw') {
            const prompt = isDeletion
                ? 'Withdraw this deletion request? The material stays published.'
                : isVouch
                ? 'Withdraw this vouch? It will be deleted.'
                : isEdit
                ? 'Withdraw these changes? The proposed edits will be discarded. The published version will stay available.'
                : 'Withdraw this submission from review? It will stay unpublished. You can edit and submit it again.'
            if (!window.confirm(prompt)) return
        }
        setNoteError(null)
        setBusy(true)
        try {
            // The note reaches the author with every decision except withdrawing (and accepting a deletion).
            await onModerate(item, decision, decision === 'needs-fixing' || decision === 'reject' || (decision === 'approve' && !isDeletion) ? trimmed : '')
        } finally {
            setBusy(false)
        }
    }

    return (
        <section className="section-shell review-page">
            <BackLink label={TAB_LABELS.admin} onClick={onBack}/>
            <header className="materials-heading mb-8">
                <div>
                    <p className="eyebrow">{queueAreaLabels[item.area]}{isEdit ? ' · Edit of approved content' : ''}{isDeletion ? ' · Deletion request' : ''}</p>
                    <h2 className="review-page__title">{item.title}</h2>
                    <p>{meta}</p>
                </div>
            </header>

            <article className="review-card">
                <div className="review-details">
                    {editing ? (
                        <QueueEditForm item={item} onCancel={() => setEditing(false)}
                                       onSave={async (payload) => {
                                           await onEdit(item, payload)
                                           setEditing(false)
                                       }}/>
                    ) : (
                        <QueueItemDetails fullPage area={item.area} itemId={item.id} title={item.title} details={item.details}/>
                    )}
                </div>
                {tagProblem ? (
                    <div className="mt-4">
                        <p className="form-error">Needs a new tag selection: {tagProblem}. Use Edit to choose valid tags before accepting.</p>
                    </div>
                ) : null}
                {submittedByMe || ownedByMe || ownsRoadmap ? (
                    <p className="review-ownership">
                        {submittedByMe ? 'You submitted this content.'
                            : isVouch && ownedByMe ? 'This vouch is about you.'
                            : ownsRoadmap ? 'This vouch is for your roadmap.'
                            : 'You are the author of this content.'}
                        {' '}Another administrator must review it.
                    </p>
                ) : null}
            </article>

            <section className="review-decision" aria-label="Decision">
                {canDecide ? (
                    <div className="review-decision__note">
                        <label htmlFor="review-note">{isVouch ? 'Note to the member' : 'Note to the author'}</label>
                        <textarea id="review-note" ref={noteRef} rows={3} maxLength={NOTE_MAX} value={note}
                                  aria-invalid={noteError ? true : undefined}
                                  aria-describedby="review-note-hint"
                                  onChange={(event) => {
                                      setNote(event.target.value)
                                      if (noteError) setNoteError(null)
                                  }}/>
                        <small id="review-note-hint" className={noteError ? 'review-decision__hint--error' : undefined}>
                            {noteError ?? (isVouch ? 'Optional. Shown to the member if you reject the vouch.' : 'Required for Needs fixing, optional for Accept and Reject.')}
                        </small>
                    </div>
                ) : null}
                <div className="review-decision__actions">
                    {canDecide ? (
                        <>
                            <button type="button" className="button button--gold" disabled={busy || Boolean(tagProblem)}
                                    onClick={() => void decide('approve')}>{isDeletion ? 'Delete material' : 'Accept'}</button>
                            {isDeletion || isVouch ? null : (
                                <button type="button" className="review-decision__button" disabled={busy}
                                        onClick={() => void decide('needs-fixing')}>Needs fixing</button>
                            )}
                            <button type="button" className="review-decision__button review-decision__button--danger" disabled={busy}
                                    onClick={() => void decide('reject')}>Reject</button>
                        </>
                    ) : null}
                    <button type="button" className="review-decision__button" aria-pressed={editing}
                            onClick={() => setEditing(!editing)} hidden={isDeletion || isVouch}>Edit</button>
                    {submittedByMe ? (
                        <button type="button" className="review-decision__button" disabled={busy}
                                onClick={() => void decide('withdraw')}>
                            {isDeletion ? 'Withdraw request' : isVouch ? 'Withdraw vouch' : isEdit ? 'Withdraw changes' : 'Withdraw submission'}
                        </button>
                    ) : null}
                </div>
            </section>
        </section>
    )
}
