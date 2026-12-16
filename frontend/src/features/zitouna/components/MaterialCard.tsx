import {useState, type ReactNode} from 'react'
import {formatShortDate} from '../../../lib/formatDate'
import type {LearningMaterial} from '../types'
import {CardMenu} from './CardMenu'
import {UpvoteButton} from '../../../components/UpvoteButton'

const MAX_TAGS = 3

const icons: Record<string, ReactNode> = {
    PDF: <path d="M6 3h8l4 4v14H6zM14 3v4h4M9 13h6M9 17h6" />,
    AUDIO: <path d="M9 18V6l10-2v12M9 18a3 3 0 1 1-3-3M19 16a3 3 0 1 1-3-3" />,
    VIDEO: <path d="M4 6h11v12H4zM15 10l5-3v10l-5-3" />,
    ROADMAP: <path d="M5 19a2 2 0 1 0 0-4 2 2 0 0 0 0 4zM19 9a2 2 0 1 0 0-4 2 2 0 0 0 0 4zM7 17h6a3 3 0 0 0 0-6h-2a3 3 0 0 1 0-6h6" />,
    METHOD: <path d="M12 3v3M12 18v3M4.2 7.5l2.6 1.5M17.2 15l2.6 1.5M4.2 16.5 6.8 15M17.2 9l2.6-1.5M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z" />,
}

function Icon({name}: {name: keyof typeof icons}) {
    return (
        <svg viewBox="0 0 24 24" width="1em" height="1em" fill="none" stroke="currentColor" strokeWidth="1.8"
             strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{icons[name]}</svg>
    )
}

interface MaterialCardProps {
    material: LearningMaterial
    isAdmin: boolean
    /** The author may edit (opens the material page with the edit form). */
    canEdit?: boolean
    /** The author may delete (or ask for deletion of) their own material. */
    canDelete?: boolean
    onDelete: (id: number) => void
}

export function MaterialCard({material, isAdmin, canEdit = false, canDelete = false, onDelete}: MaterialCardProps) {
    const status = material.moderationStatus
    // Signed thumbnail links expire; an image that fails to load falls back to the placeholder.
    const [thumbnailFailed, setThumbnailFailed] = useState(false)
    const hiddenTags = Math.max(0, material.tags.length - MAX_TAGS)
    const byline = [material.authorUsername, material.createdAt ? formatShortDate(material.createdAt) : null]
        .filter(Boolean).join(' · ')
    const grade = material.gradeNote?.trim()
    const method = material.methodUsed?.trim()
    const roadmap = material.roadmapFollowed?.trim()

    return (
        <article className="material-card" data-type={material.type}>
            <div className="material-card__thumb">
                <span className="material-card__placeholder"><Icon name={material.type} /></span>
                {material.thumbnailUrl && !thumbnailFailed ? (
                    <img className="material-card__image" src={material.thumbnailUrl} alt="" loading="lazy"
                         onError={() => setThumbnailFailed(true)} />
                ) : null}
                <span className="material-type material-card__badge">{material.type}</span>
                {isAdmin || canEdit || canDelete ? (
                    <CardMenu label={`Actions for ${material.title}`}
                              onEdit={canEdit ? () => { window.location.hash = `#zitouna/materials/${material.id}/edit` } : undefined}
                              onDelete={isAdmin || canDelete ? () => onDelete(material.id) : undefined} />
                ) : null}
            </div>

            <div className="material-card__body">
                <div className="flex min-h-6 items-center">
                    {status === 'PENDING' ? (
                        <span className="inline-flex items-center rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/40 dark:text-amber-300">
                            Awaiting admin approval
                        </span>
                    ) : status === 'NEEDS_FIXING' ? (
                        <span className="inline-flex items-center rounded-full bg-orange-50 px-2.5 py-0.5 text-xs font-medium text-orange-800 dark:bg-orange-900/40 dark:text-orange-300">
                            Needs fixing
                        </span>
                    ) : status === 'WITHDRAWN' ? (
                        <span className="tag-pill">Withdrawn</span>
                    ) : status === 'REJECTED' ? (
                        <span className="inline-flex items-center rounded-full bg-rose-100 px-2.5 py-0.5 text-xs font-medium text-rose-800 dark:bg-rose-900/40 dark:text-rose-300">
                            Rejected
                        </span>
                    ) : null}
                </div>

                <h3 className="material-card__title">
                    <a href={`#zitouna/materials/${material.id}`} className="material-card__link">{material.title}</a>
                </h3>
                {byline ? <small className="material-card__byline">{byline}</small> : null}

                <div className="material-card__footer">
                {material.tags.length > 0 ? (
                    <div className="tag-row material-card__tags">
                        {material.tags.slice(0, MAX_TAGS).map((tag) => <span key={tag.id}>#{tag.name}</span>)}
                        {hiddenTags > 0 ? <span aria-label={`${hiddenTags} more tags`}>+{hiddenTags}</span> : null}
                    </div>
                ) : null}

                {grade || method || roadmap || material.upvotes != null ? (
                    <div className="material-card__chips">
                        {grade ? <span className="material-chip" title={`Grade: ${grade}`} aria-label={`Grade: ${grade}`}>★ {grade}</span> : null}
                        {method ? <span className="material-chip" title={`Method used: ${method}`} aria-label={`Method used: ${method}`}><Icon name="METHOD" /></span> : null}
                        {roadmap ? <span className="material-chip" title={`Roadmap followed: ${roadmap}`} aria-label={`Roadmap followed: ${roadmap}`}><Icon name="ROADMAP" /></span> : null}
                        <UpvoteButton type="material" id={material.id} upvotes={material.upvotes} upvoted={material.upvoted}
                                      authorId={material.authorId} className="ml-auto" />
                    </div>
                ) : null}
                </div>
            </div>
        </article>
    )
}
