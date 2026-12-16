import {useMemo, useState, type ReactNode} from 'react'
import {diffTags, diffText, sameTags, type DiffPart} from '../reviewDiff'
import {isGraphUnchanged, type GraphDiff, type GraphEdgeChange, type GraphFieldChange, type GraphNodeChange} from '../graphDiff'
import {NODE_TYPE_LABELS} from '../../roadmap/components/RoadmapFlowNode'

/**
 * One field of an edit under review, published value first. `text` is compared word by word, `value`
 * (short values such as a grade) as "from → to", `tags` as added and removed pills.
 */
export type ReviewField =
    | {kind: 'text' | 'value'; label: string; before: string; after: string}
    | {kind: 'tags'; label: string; before: string[]; after: string[]}
    /** Files by name; added and removed come from the server, so two files with one name stay apart. */
    | {kind: 'files'; label: string; added: string[]; removed: string[]; kept: string[]}
    /** One line per item (a post's links: "Forum post: Title"); lines added and removed are listed. */
    | {kind: 'lines'; label: string; before: string[]; after: string[]}

/** Unchanged stretches longer than this are folded to their edges, so long posts stay reviewable. */
const FOLD_AT = 1200
const FOLD_CONTEXT = 280

const isChanged = (field: ReviewField): boolean =>
    field.kind === 'files' ? field.added.length > 0 || field.removed.length > 0
        : field.kind === 'lines' ? field.before.join('\n') !== field.after.join('\n')
        : field.kind === 'tags' ? !sameTags(field.before, field.after) : field.before !== field.after

/** What an edit of approved content changes, field by field (admin review page). */
export default function ReviewDiff({fields, noChangeNote = 'This edit does not change any field.'}: {fields: ReviewField[]; noChangeNote?: string}) {
    const changed = fields.filter(isChanged)
    const unchanged = fields.filter((field) => !isChanged(field))
    return (
        <div className="review-diff">
            <div className="review-diff__legend" aria-hidden="true">
                Changes against the published version: <ins>added</ins> <del>removed</del>
            </div>
            {changed.length === 0 ? (
                <div className="review-diff__note">{noChangeNote}</div>
            ) : changed.map((field) => (
                <section key={field.label} className="review-diff__field" aria-label={`${field.label}, changed`}>
                    <h3 className="review-diff__label">{field.label}</h3>
                    {field.kind === 'files' ? <FileChanges added={field.added} removed={field.removed} kept={field.kept}/>
                        : field.kind === 'lines' ? <LinkChanges before={field.before.join('\n')} after={field.after.join('\n')}/>
                        : field.kind === 'tags' ? <TagChanges before={field.before} after={field.after}/>
                        : field.kind === 'value' ? <ValueChange before={field.before} after={field.after}/>
                            : <TextChanges before={field.before} after={field.after}/>}
                </section>
            ))}
            {unchanged.length > 0 ? (
                <details className="review-diff__unchanged">
                    <summary>{unchanged.length === 1 ? '1 field unchanged' : `${unchanged.length} fields unchanged`}</summary>
                    {unchanged.map((field) => (
                        <div key={field.label} className="review-diff__field">
                            <h3 className="review-diff__label">{field.label}</h3>
                            {field.kind === 'files' ? <FileChanges added={[]} removed={[]} kept={field.kept}/>
                                : field.kind === 'lines' ? <LineList lines={field.after}/>
                                : field.kind === 'tags' ? <TagList tags={field.after}/> : <p className="review-diff__text">{field.after || <Empty/>}</p>}
                        </div>
                    ))}
                </details>
            ) : null}
        </div>
    )
}

function Empty() {
    return <span className="review-diff__empty">(empty)</span>
}

function Added({children}: {children: ReactNode}) {
    return <ins><span className="sr-only">Added: </span>{children}</ins>
}

function Removed({children}: {children: ReactNode}) {
    return <del><span className="sr-only">Removed: </span>{children}</del>
}

function TextChanges({before, after}: {before: string; after: string}) {
    const parts = useMemo(() => diffText(before, after), [before, after])
    if (!parts) {
        // Too many changes to line up in time: show both versions whole.
        return (
            <>
                <div className="review-diff__note">Too many changes to compare word by word. Both versions in full:</div>
                <p className="review-diff__text"><Removed>{before}</Removed></p>
                <p className="review-diff__text"><Added>{after}</Added></p>
            </>
        )
    }
    return (
        <p className="review-diff__text">
            {parts.map((part, index) => part.kind === 'added' ? <Added key={index}>{part.text}</Added>
                : part.kind === 'removed' ? <Removed key={index}>{part.text}</Removed>
                    : <Unchanged key={index} part={part} first={index === 0} last={index === parts.length - 1}/>)}
        </p>
    )
}

/** Kept text; a long stretch shows only the words next to the changes until it is opened. */
function Unchanged({part, first, last}: {part: DiffPart; first: boolean; last: boolean}) {
    const [open, setOpen] = useState(false)
    const text = part.text
    if (open || text.length <= FOLD_AT) return <>{text}</>
    const head = first ? '' : cutAtSpace(text.slice(0, FOLD_CONTEXT), 'end')
    const tail = last ? '' : cutAtSpace(text.slice(-FOLD_CONTEXT), 'start')
    const hidden = text.length - head.length - tail.length
    return (
        <>
            {head}
            <button type="button" className="review-diff__expand" onClick={() => setOpen(true)}>
                Show {hidden.toLocaleString('en')} unchanged characters
            </button>
            {tail}
        </>
    )
}

/** Trims a cut-off word from one end so a fold never splits a word. */
function cutAtSpace(text: string, side: 'start' | 'end'): string {
    if (side === 'end') {
        const at = text.search(/\s\S*$/)
        return at > 0 ? text.slice(0, at + 1) : text
    }
    const at = text.search(/\s/)
    return at >= 0 ? text.slice(at) : text
}

function ValueChange({before, after}: {before: string; after: string}) {
    return (
        <p className="review-diff__text review-diff__value">
            {before ? <Removed>{before}</Removed> : <Empty/>}
            <span aria-hidden="true"> → </span><span className="sr-only">changed to</span>
            {after ? <Added>{after}</Added> : <Empty/>}
        </p>
    )
}

function FileChanges({added, removed, kept}: {added: string[]; removed: string[]; kept: string[]}) {
    if (added.length + removed.length + kept.length === 0) return <Empty/>
    return (
        <ul className="review-diff__tags">
            {added.map((name, index) => (
                <li key={`+${index}`} className="tag-pill review-diff__tag--added">
                    <span aria-hidden="true">+</span><span className="sr-only">Added file</span> {name}
                </li>
            ))}
            {removed.map((name, index) => (
                <li key={`-${index}`} className="tag-pill review-diff__tag--removed">
                    <span aria-hidden="true">−</span><span className="sr-only">Removed file</span> <s>{name}</s>
                </li>
            ))}
            {kept.map((name, index) => <li key={`=${index}`} className="tag-pill">{name}</li>)}
        </ul>
    )
}

function TagChanges({before, after}: {before: string[]; after: string[]}) {
    const {added, removed, kept} = diffTags(before, after)
    return (
        <ul className="review-diff__tags">
            {added.map((tag) => (
                <li key={`+${tag}`} className="tag-pill review-diff__tag--added">
                    <span aria-hidden="true">+</span><span className="sr-only">Added tag</span> #{tag}
                </li>
            ))}
            {removed.map((tag) => (
                <li key={`-${tag}`} className="tag-pill review-diff__tag--removed">
                    <span aria-hidden="true">−</span><span className="sr-only">Removed tag</span> <s>#{tag}</s>
                </li>
            ))}
            {kept.map((tag) => <li key={tag} className="tag-pill">#{tag}</li>)}
        </ul>
    )
}

function LineList({lines}: {lines: string[]}) {
    if (lines.length === 0) return <p className="review-diff__text"><Empty/></p>
    return <ul className="review-graph-diff__links">{lines.map((line) => <li key={line}>{line}</li>)}</ul>
}

function TagList({tags}: {tags: string[]}) {
    if (tags.length === 0) return <p className="review-diff__text"><Empty/></p>
    return <ul className="review-diff__tags">{tags.map((tag) => <li key={tag} className="tag-pill">#{tag}</li>)}</ul>
}

const GRAPH_FIELD_LABELS: Record<GraphFieldChange['field'], string> = {
    title: 'Title',
    subtitle: 'Subtitle',
    notes: 'Notes',
    type: 'Type',
    gate: 'Gate',
    position: 'Position',
    linkedRoadmap: 'Own roadmap',
    links: 'Links',
}

/** Steps and connections a roadmap edit adds, removes or changes (admin review page, Step 7). */
export function RoadmapGraphDiff({diff}: {diff: GraphDiff}) {
    return (
        <section className="review-diff review-graph-diff" aria-label="Graph, changes">
            <h3 className="review-diff__label">Graph</h3>
            {isGraphUnchanged(diff) ? <div className="review-diff__note">The graph is unchanged.</div> : (
                <>
                    <NodeGroup title="Steps added" nodes={diff.addedNodes} mark="added"/>
                    <NodeGroup title="Steps removed" nodes={diff.removedNodes} mark="removed"/>
                    {diff.changedNodes.length > 0 ? (
                        <div className="review-graph-diff__group">
                            <h4 className="review-graph-diff__heading">Steps changed</h4>
                            <ul className="review-graph-diff__list">
                                {diff.changedNodes.map((node) => (
                                    <li key={node.id} className="review-graph-diff__node">
                                        <NodeName node={node}/>
                                        <dl className="review-graph-diff__fields">
                                            {node.changes.map((change) => (
                                                <div key={change.field} className="review-graph-diff__field">
                                                    <dt>{GRAPH_FIELD_LABELS[change.field]}</dt>
                                                    <dd><GraphFieldValue change={change}/></dd>
                                                </div>
                                            ))}
                                        </dl>
                                    </li>
                                ))}
                            </ul>
                        </div>
                    ) : null}
                    <EdgeGroup title="Connections added" edges={diff.addedEdges} mark="added"/>
                    <EdgeGroup title="Connections removed" edges={diff.removedEdges} mark="removed"/>
                </>
            )}
        </section>
    )
}

function NodeName({node}: {node: GraphNodeChange}) {
    return (
        <>
            <span className="review-graph-diff__title">{node.title || 'Untitled step'}</span>
            <span className="review-graph-diff__type">{NODE_TYPE_LABELS[node.nodeType]}</span>
        </>
    )
}

function NodeGroup({title, nodes, mark}: {title: string; nodes: GraphNodeChange[]; mark: 'added' | 'removed'}) {
    if (nodes.length === 0) return null
    const Mark = mark === 'added' ? Added : Removed
    return (
        <div className="review-graph-diff__group">
            <h4 className="review-graph-diff__heading">{title}</h4>
            <ul className="review-graph-diff__list">
                {nodes.map((node) => (
                    <li key={node.id} className="review-graph-diff__node">
                        <Mark><span className="review-graph-diff__title">{node.title || 'Untitled step'}</span></Mark>
                        <span className="review-graph-diff__type">{NODE_TYPE_LABELS[node.nodeType]}</span>
                    </li>
                ))}
            </ul>
        </div>
    )
}

function EdgeGroup({title, edges, mark}: {title: string; edges: GraphEdgeChange[]; mark: 'added' | 'removed'}) {
    if (edges.length === 0) return null
    const Mark = mark === 'added' ? Added : Removed
    return (
        <div className="review-graph-diff__group">
            <h4 className="review-graph-diff__heading">{title}</h4>
            <ul className="review-graph-diff__list">
                {edges.map((edge) => (
                    <li key={`${edge.sourceId}->${edge.targetId}`} className="review-graph-diff__node">
                        <Mark>
                            {edge.sourceTitle || 'Untitled step'}
                            <span aria-hidden="true"> → </span><span className="sr-only"> leads to </span>
                            {edge.targetTitle || 'Untitled step'}
                        </Mark>
                    </li>
                ))}
            </ul>
        </div>
    )
}

function GraphFieldValue({change}: {change: GraphFieldChange}) {
    const {field, before, after} = change
    switch (field) {
        case 'notes':
            return <TextChanges before={before ?? ''} after={after ?? ''}/>
        case 'position':
            return <span className="review-diff__text">Moved on the board</span>
        case 'type':
            return <ValueChange before={typeLabel(before)} after={typeLabel(after)}/>
        case 'gate':
            return <ValueChange before={before === 'true' ? 'Gate' : 'No gate'} after={after === 'true' ? 'Gate' : 'No gate'}/>
        case 'linkedRoadmap':
            return <ValueChange before={before ? 'Linked' : ''} after={after ? 'Linked' : ''}/>
        case 'links':
            return <LinkChanges before={before} after={after}/>
        default:
            return <ValueChange before={before ?? ''} after={after ?? ''}/>
    }
}

/** Links added and removed on a step, one per line; links kept as they were are not repeated. */
function LinkChanges({before, after}: {before: string | null; after: string | null}) {
    const lines = (value: string | null) => (value ? value.split('\n').filter((line) => line.trim()) : [])
    const old = lines(before)
    const next = lines(after)
    const removed = old.filter((line) => !next.includes(line))
    const added = next.filter((line) => !old.includes(line))
    if (removed.length === 0 && added.length === 0) {
        return <span className="review-diff__text">Order changed</span>
    }
    return (
        <ul className="review-graph-diff__links">
            {removed.map((line) => <li key={`-${line}`}><Removed>{line}</Removed></li>)}
            {added.map((line) => <li key={`+${line}`}><Added>{line}</Added></li>)}
        </ul>
    )
}

function typeLabel(value: string | null): string {
    return value && value in NODE_TYPE_LABELS ? NODE_TYPE_LABELS[value as GraphNodeChange['nodeType']] : (value ?? '')
}
