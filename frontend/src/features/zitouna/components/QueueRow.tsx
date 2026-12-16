import {formatShortDate} from '../../../lib/formatDate'
import type {ModerationQueueItem, ModerationStatus} from '../types'

export const queueAreaLabels: Record<ModerationQueueItem['area'], string> = {
    FORUM: 'Forum post',
    ROADMAP: 'Roadmap',
    LEARNING_MATERIAL: 'Learning material',
    VOUCH: 'Vouch',
}

const statusLabels: Partial<Record<ModerationStatus, string>> = {
    PENDING: 'Pending',
    NEEDS_FIXING: 'Needs fixing',
}

export const queueStatusLabel = (status: ModerationStatus) => statusLabels[status] ?? 'Pending'

export const reviewHash = (item: Pick<ModerationQueueItem, 'area' | 'id'>) => `#zitouna/admin/${item.area}/${item.id}`

const tagNames = (value: unknown): string[] => Array.isArray(value) ? value.filter((tag): tag is string => typeof tag === 'string') : []

/** One compact entry of the approval queue; the whole row opens the review page. */
export function QueueRow({item}: {item: ModerationQueueItem}) {
    const isEdit = Boolean(item.details.reviewKind)
    const isDeletion = Boolean(item.details.deletionRequest)
    const tagProblem = item.details.tagProblem ? String(item.details.tagProblem) : null
    const tags = tagNames(item.details.tags)
    const meta = [
        item.authorUsername || 'Unknown author',
        item.submittedAt ? `Submitted ${formatShortDate(item.submittedAt)}` : null,
    ].filter(Boolean).join(' · ')

    return (
        <a className="queue-row" href={reviewHash(item)}>
            <span className="queue-row__badges">
                <span className="queue-badge">{queueAreaLabels[item.area]}</span>
                {isEdit ? <span className="queue-badge queue-badge--edit">Edit</span> : null}
                {isDeletion ? <span className="queue-badge queue-badge--problem">Deletion request</span> : null}
                <span className={`queue-badge${item.status === 'NEEDS_FIXING' ? ' queue-badge--fixing' : ''}`}>
                    {queueStatusLabel(item.status)}
                </span>
                {tagProblem ? (
                    <span className="queue-badge queue-badge--problem" title={`Tag problem: ${tagProblem}`}>
                        <span aria-hidden="true">⚠</span> Tag problem
                    </span>
                ) : null}
            </span>
            <span className="queue-row__title">{item.title}</span>
            <span className="queue-row__meta">{meta}</span>
            {tags.length > 0 ? (
                <span className="tag-row">{tags.map((tag) => <span key={tag}>#{tag}</span>)}</span>
            ) : null}
        </a>
    )
}
