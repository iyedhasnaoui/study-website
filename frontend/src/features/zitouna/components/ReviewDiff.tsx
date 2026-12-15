import {useMemo, useState, type ReactNode} from 'react'
import {diffTags, diffText, sameTags, type DiffPart} from '../reviewDiff'

/**
 * One field of an edit under review, published value first. `text` is compared word by word, `value`
 * (short values such as a grade) as "from → to", `tags` as added and removed pills.
 */
export type ReviewField =
    | {kind: 'text' | 'value'; label: string; before: string; after: string}
    | {kind: 'tags'; label: string; before: string[]; after: string[]}

/** Unchanged stretches longer than this are folded to their edges, so long posts stay reviewable. */
const FOLD_AT = 1200
const FOLD_CONTEXT = 280

const isChanged = (field: ReviewField): boolean =>
    field.kind === 'tags' ? !sameTags(field.before, field.after) : field.before !== field.after

/** What an edit of approved content changes, field by field (admin review page). */
export default function ReviewDiff({fields}: {fields: ReviewField[]}) {
    const changed = fields.filter(isChanged)
    const unchanged = fields.filter((field) => !isChanged(field))
    return (
        <div className="review-diff">
            <div className="review-diff__legend" aria-hidden="true">
                Changes against the published version: <ins>added</ins> <del>removed</del>
            </div>
            {changed.length === 0 ? (
                <div className="review-diff__note">This edit does not change any field.</div>
            ) : changed.map((field) => (
                <section key={field.label} className="review-diff__field" aria-label={`${field.label}, changed`}>
                    <h3 className="review-diff__label">{field.label}</h3>
                    {field.kind === 'tags' ? <TagChanges before={field.before} after={field.after}/>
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
                            {field.kind === 'tags' ? <TagList tags={field.after}/> : <p className="review-diff__text">{field.after || <Empty/>}</p>}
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

function TagList({tags}: {tags: string[]}) {
    if (tags.length === 0) return <p className="review-diff__text"><Empty/></p>
    return <ul className="review-diff__tags">{tags.map((tag) => <li key={tag} className="tag-pill">#{tag}</li>)}</ul>
}
