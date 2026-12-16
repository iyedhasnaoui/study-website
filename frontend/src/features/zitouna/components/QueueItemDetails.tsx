import {lazy, Suspense, useState, type ReactNode} from 'react'
import {ReviewFileList} from '../ReviewFileList'
import {readReviewFiles, type ReviewFile} from '../reviewFiles'
import {getRoadmapHash} from '../../roadmap/roadmapRoutes'
import {LINK_TARGET_LABELS, linkHref} from '../../roadmap/nodeLinks'
import type {RoadmapNodeLink, RoadmapVouchTarget} from '../../roadmap/types'
import {RoadmapNodeLinks} from '../../roadmap/components/RoadmapNodeLinks'
import {rememberAdminOrigin} from '../../../lib/zitounaOrigin'
import type {ReviewField} from './ReviewDiff'
import {graphHighlight, readGraphDiff} from '../graphDiff'

const QueueRoadmapPreview = lazy(() => import('./QueueRoadmapPreview'))
// Loaded only when an edit of approved content is reviewed (brings in the diff library).
const ReviewDiff = lazy(() => import('./ReviewDiff'))
const RoadmapGraphDiff = lazy(() => import('./ReviewDiff').then((module) => ({default: module.RoadmapGraphDiff})))

const DETAILS_PREVIEW = 300

/** `title` is the title under review (for an edit: the proposed one), compared with `details.publishedTitle`. */
export function QueueItemDetails({area, itemId, title = '', details, fullPage}: {area: string; itemId: number; title?: string; fullPage: boolean; details: Record<string, unknown>}): ReactNode {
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

    // An edit of approved content: each field compared with what readers see now. A published value the
    // backend leaves out (forum tags when the edit kept them) means the field did not change.
    const textField = (kind: 'text' | 'value', label: string, publishedKey: string, value: string): ReviewField => ({
        kind, label, after: value, before: publishedKey in details ? str(details[publishedKey]) : value,
    })
    const tagField = (value: string[]): ReviewField => ({
        kind: 'tags', label: 'Tags', after: value, before: 'publishedTags' in details ? tags(details.publishedTags) : value,
    })
    // What the edit does to the post's files (marked by the server), shown like tags: added and removed.
    const fileField = (files: ReviewFile[]): ReviewField => ({
        kind: 'files', label: 'Files',
        added: files.filter((file) => file.change === 'added').map((file) => file.filename),
        removed: files.filter((file) => file.change === 'removed').map((file) => file.filename),
        kept: files.filter((file) => !file.change).map((file) => file.filename),
    })
    // A post's links, one line each; the published ones are sent only when the edit changes them.
    const linkField = (): ReviewField => ({
        kind: 'lines', label: 'Links', after: tags(details.links),
        before: 'publishedLinks' in details ? tags(details.publishedLinks) : tags(details.links),
    })
    const renderDiff = (fields: ReviewField[], noChangeNote?: string): ReactNode => (
        <Suspense fallback={null}><ReviewDiff fields={fields} noChangeNote={noChangeNote}/></Suspense>
    )

    if (area === 'FORUM') {
        const reviewKind = str(details.reviewKind)
        const content = str(details.content)
        const version = details.version
        const tagList = tags(details.tags)

        return (
            <div className="space-y-3">
                {version != null ? <div className="text-xs text-slate-500 dark:text-zinc-400">Version {String(version)}</div> : null}
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderDiff([
                    textField('text', 'Title', 'publishedTitle', title),
                    textField('text', 'Content', 'publishedContent', content),
                    tagField(tagList),
                    linkField(),
                    fileField(readReviewFiles(details.reviewFiles)),
                ]) : (
                    <>
                        {renderTagList(tagList, 'Tags')}
                        {renderTextBlock(content, 'Content', 'forum-content')}
                        <RoadmapNodeLinks
                            links={Array.isArray(details.linkItems) ? details.linkItems as RoadmapNodeLink[] : []}
                            heading="h3"
                        />
                    </>
                )}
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
                {details.deletionRequest ? (
                    <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">
                        The author asked to delete this approved material. Accepting removes it and its file for good.
                    </div>
                ) : null}
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderDiff([
                    textField('text', 'Title', 'publishedTitle', title),
                    textField('text', 'Description', 'publishedDescription', description),
                    tagField(tagList),
                    textField('value', 'Grade', 'publishedGrade', grade),
                    textField('text', 'Solution approach', 'publishedSolutionApproach', solutionApproach),
                    textField('text', 'Method used', 'publishedMethod', method),
                    textField('text', 'Roadmap followed', 'publishedRoadmap', roadmap),
                    // Sent only when the edit replaces the file: "File: old → new".
                    textField('value', 'File', 'publishedFilename', filename),
                ]) : (
                    <>
                        {renderTextBlock(description, 'Description', 'lm-description')}
                        {renderTagList(tagList, 'Tags')}
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                            {renderMetaField('Grade', grade)}
                            {renderMetaField('Solution approach', solutionApproach)}
                            {renderMetaField('Method used', method)}
                            {renderMetaField('Roadmap followed', roadmap)}
                        </div>
                    </>
                )}
                <ReviewFileList fullPage={fullPage} files={readReviewFiles(details.reviewFiles)} />
            </div>
        )
    }

    if (area === 'VOUCH') {
        const roadmapId = Number(details.roadmapId)
        const nodeId = Number(details.nodeId)
        const stepHash = getRoadmapHash({name: 'node', roadmapId, nodeId})
        const targetType = str(details.targetType) as RoadmapVouchTarget | ''
        const targetId = details.targetId == null ? null : Number(details.targetId)
        const targetTitle = str(details.targetTitle)
        const targetLink = targetType && targetId != null
            ? linkHref({targetType, targetId, url: null, label: null, available: true})
            : null
        const addedBy = details.addedBySelf ? 'The member themselves' : str(details.addedBy) || 'Unknown'
        return (
            <div className="space-y-3">
                <p className="text-sm leading-6">
                    <strong>{str(details.voucherUsername)}</strong> confirms having done this roadmap step.
                    Readers see it as “Confirmed by …” once accepted.
                </p>
                {renderMetaField('Step', str(details.nodeTitle))}
                {renderMetaField('Roadmap', str(details.roadmapTitle) + (details.roadmapPublished ? '' : ' (not published yet)'))}
                {renderMetaField('Added by', addedBy)}
                {renderTextBlock(str(details.note), 'Note', 'vouch-note')}
                {targetType && targetLink ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400)">
                            Linked {LINK_TARGET_LABELS[targetType].toLowerCase()}
                        </div>
                        {targetTitle ? (
                            <a className="roadmap-link" href={targetLink}
                               onClick={() => rememberAdminOrigin(targetLink)}>{targetTitle}</a>
                        ) : <p className="text-sm leading-6">Removed or no longer public</p>}
                    </div>
                ) : null}
                <a className="roadmap-link" href={stepHash} onClick={() => rememberAdminOrigin(stepHash)}>
                    Open the step in its roadmap →
                </a>
            </div>
        )
    }

    if (area === 'ROADMAP') {
        const reviewKind = str(details.reviewKind)
        const description = str(details.description)
        const tagList = tags(details.tags)
        // Edits only: steps and connections changed, and the same steps marked on the pending graph.
        const graphDiff = reviewKind ? readGraphDiff(details.graphDiff) : null
        return (
            <div className="space-y-3">
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderDiff([
                    textField('text', 'Title', 'publishedTitle', title),
                    textField('text', 'Description', 'publishedDescription', description),
                    tagField(tagList),
                ], 'Title, description and tags are unchanged.') : renderTextBlock(description, 'Description', 'roadmap-description')}
                {graphDiff ? <Suspense fallback={null}><RoadmapGraphDiff diff={graphDiff}/></Suspense> : null}
                <a className="roadmap-link" href={getRoadmapHash({name: 'detail', roadmapId: itemId})}
                   onClick={() => rememberAdminOrigin(getRoadmapHash({name: 'detail', roadmapId: itemId}))}>
                    Open roadmap →
                </a>
                {reviewKind ? null : renderTagList(tagList, 'Tags')}
                {fullPage ? <Suspense fallback={null}><QueueRoadmapPreview roadmapId={itemId} highlight={graphDiff ? graphHighlight(graphDiff) : undefined} /></Suspense> : null}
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
