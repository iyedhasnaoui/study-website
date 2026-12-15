import {lazy, Suspense, useState, type ReactNode} from 'react'
import {ReviewFileList} from '../ReviewFileList'
import {readReviewFiles} from '../reviewFiles'
import {getRoadmapHash} from '../../roadmap/roadmapRoutes'
import {rememberAdminOrigin} from '../../../lib/zitounaOrigin'

const QueueRoadmapPreview = lazy(() => import('./QueueRoadmapPreview'))

const DETAILS_PREVIEW = 300

export function QueueItemDetails({area, itemId, details, fullPage}: {area: string; itemId: number; fullPage: boolean; details: Record<string, unknown>}): ReactNode {
    const [expandedBlocks, setExpandedBlocks] = useState<Set<string>>(new Set())
    const str = (v: unknown): string => (v == null || v === '' ? '' : String(v))
    const tags = (v: unknown): string[] => {
        if (Array.isArray(v)) return v.filter((t) => typeof t === 'string').map(String)
        return []
    }

    const toggleBlock = (id: string) => {
        setExpandedBlocks((prev) => {
            const next = new Set(prev)
            if (next.has(id)) next.delete(id)
            else next.add(id)
            return next
        })
    }

    const renderTextBlock = (text: string, label: string, blockId?: string): ReactNode => {
        if (!text) return null
        const id = blockId ?? label
        const isLong = !fullPage && text.length > DETAILS_PREVIEW
        const isExpanded = expandedBlocks.has(id)
        return (
            <div className="min-w-0 overflow-hidden">
                <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">{label}</div>
                <p className="break-words flex-none text-sm leading-6 overflow-hidden" style={{maxWidth: '100%', wordBreak: 'break-word', overflowWrap: 'break-word'}}>
                    {isLong && !isExpanded ? `${text.slice(0, DETAILS_PREVIEW).trimEnd()}…` : text}
                </p>
                {isLong ? (
                    <button
                        type="button"
                        onClick={() => toggleBlock(id)}
                        className="mt-1 text-sm font-semibold text-(--gold-600) underline dark:text-(--gold-400)"
                    >
                        {isExpanded ? 'Show less' : 'Show more'}
                    </button>
                ) : null}
            </div>
        )
    }

    const renderMetaField = (label: string, value: string): ReactNode => {
        if (!value) return null
        return (
            <div className="min-w-0">
                <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400)">{label}</div>
                <div className="text-sm leading-6 break-words flex-none" style={{maxWidth: '100%', wordBreak: 'break-word', overflowWrap: 'break-word'}}>{value}</div>
            </div>
        )
    }

    const renderTagList = (tagList: string[], label: string): ReactNode => tagList.length > 0 ? (
        <div className="min-w-0">
            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">{label}</div>
            <div className="flex flex-wrap gap-1">
                {tagList.map((tag) => (
                    <span key={tag} className="tag-pill">#{tag}</span>
                ))}
            </div>
        </div>
    ) : null

    // An edit of approved content: what readers see now, next to the pending version below it.
    const renderPublished = (id: string, textLabel: string, textKey: string): ReactNode => {
        const publishedTitle = str(details.publishedTitle)
        const publishedText = str(details[textKey])
        const publishedTags = tags(details.publishedTags)
        if (!publishedTitle && !publishedText && publishedTags.length === 0) return null
        return (
            <div className="space-y-2 border-l-2 border-(--line) pl-3 dark:border-[rgba(221,181,91,.16)]">
                {publishedTitle ? renderMetaField('Published title', publishedTitle) : null}
                {renderTextBlock(publishedText, textLabel, id)}
                {renderTagList(publishedTags, 'Published tags')}
            </div>
        )
    }

    if (area === 'FORUM') {
        const reviewKind = str(details.reviewKind)
        const content = str(details.content)
        const version = details.version
        const tagList = tags(details.tags)

        return (
            <div className="space-y-3">
                {version != null ? <div className="text-xs text-slate-500 dark:text-zinc-400">Version {String(version)}</div> : null}
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
                {reviewKind ? renderPublished('forum-published-content', 'Published content', 'publishedContent') : null}
                {renderTextBlock(content, reviewKind ? 'Pending content' : 'Content', 'forum-content')}
                <ReviewFileList fullPage={fullPage} files={readReviewFiles(details.reviewFiles)} />
            </div>
        )
    }

    if (area === 'LEARNING_MATERIAL') {
        const reviewKind = str(details.reviewKind)
        const type = str(details.type)
        const description = str(details.description)
        const tagList = tags(details.tags)
        const grade = str(details.grade)
        const solutionApproach = str(details.solutionApproach)
        const method = str(details.method)
        const roadmap = str(details.roadmap)
        const filename = str(details.filename)

        return (
            <div className="space-y-3">
                <div className="flex flex-wrap gap-2 items-center">
                    {type ? (
                        <span className="inline-block px-2 py-0.5 text-xs font-bold uppercase tracking-widest rounded-md bg-(--gold-500)/15 text-(--gold-600) dark:text-(--gold-400)">
                            {type}
                        </span>
                    ) : null}
                    {filename && !fullPage ? (
                        <span className="text-xs text-slate-500 dark:text-zinc-400 italic">📎 {filename}</span>
                    ) : null}
                </div>
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderPublished('lm-published-description', 'Published description', 'publishedDescription') : null}
                {renderTextBlock(description, reviewKind ? 'Pending description' : 'Description', 'lm-description')}
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                    {renderMetaField('Grade', grade)}
                    {renderMetaField('Solution approach', solutionApproach)}
                    {renderMetaField('Method used', method)}
                    {renderMetaField('Roadmap followed', roadmap)}
                </div>
                <ReviewFileList fullPage={fullPage} files={readReviewFiles(details.reviewFiles)} />
            </div>
        )
    }

    if (area === 'ROADMAP') {
        const reviewKind = str(details.reviewKind)
        const description = str(details.description)
        const tagList = tags(details.tags)
        return (
            <div className="space-y-3">
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderPublished('roadmap-published-description', 'Published description', 'publishedDescription') : null}
                {renderTextBlock(description, reviewKind ? 'Pending description' : 'Description', 'roadmap-description')}
                <a className="roadmap-link" href={getRoadmapHash({name: 'detail', roadmapId: itemId})}
                   onClick={() => rememberAdminOrigin(getRoadmapHash({name: 'detail', roadmapId: itemId}))}>
                    Open roadmap →
                </a>
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
                {fullPage ? <Suspense fallback={null}><QueueRoadmapPreview roadmapId={itemId} /></Suspense> : null}
            </div>
        )
    }

    // Fallback: render unknown keys
    return (
        <div className="space-y-2">
            {Object.entries(details).map(([key, value]) => {
                if (Array.isArray(value)) {
                    return (
                        <div key={key} className="min-w-0">
                            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400)">{key}</div>
                            <div className="flex flex-wrap gap-1 mt-1">
                                {value.map((v, i) => (
                                    <span key={i} className="inline-block px-2 py-0.5 text-xs font-semibold rounded-md bg-slate-100 text-slate-700 dark:bg-slate-700 dark:text-slate-200">
                                        {String(v)}
                                    </span>
                                ))}
                            </div>
                        </div>
                    )
                }
                return renderMetaField(key, String(value))
            })}
        </div>
    )
}
