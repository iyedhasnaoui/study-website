import {useEffect, useMemo, useState} from 'react'
import {getApiErrorMessage} from '../../../lib/apiClient'
import {Pagination} from '../../../components/Pagination'
import type {TagField, TagTypeDefinition, ZitounaTag} from '../types'

const FIELD_LABELS: Record<TagField, string> = {
    INSTITUTION: 'Institution',
    PROGRAM: 'Program / position',
    TOPIC: 'Topic',
    SUBTOPIC: 'Subtopic',
}
const FIELDS = Object.keys(FIELD_LABELS) as TagField[]
const PAGE_SIZE = 20

interface TagManagerProps {
    /** The approved tags already loaded by the Zitouna page. */
    tags: ZitounaTag[]
    /** Active tag types. */
    tagTypes: TagTypeDefinition[]
    /** Resolves to the number of published contributions the edit sends to "needs fixing". */
    onCheck: (tag: ZitounaTag, name: string, typeId: number) => Promise<number>
    onSave: (tag: ZitounaTag, name: string, typeId: number) => Promise<number>
}

/** Admin list of approved tags, filtered client-side, each row editable in place. */
export function TagManager({tags, tagTypes, onCheck, onSave}: TagManagerProps) {
    const [query, setQuery] = useState('')
    const [field, setField] = useState<TagField | ''>('')
    const [type, setType] = useState('')
    const [page, setPage] = useState(0)

    const filtered = useMemo(() => {
        const needle = query.trim().toLowerCase()
        return tags
            .filter((tag) => !field || tag.field === field)
            .filter((tag) => !type || tag.type === type)
            .filter((tag) => !needle || tag.name.toLowerCase().includes(needle)
                || tag.aliases.some((alias) => alias.toLowerCase().includes(needle)))
            .sort((a, b) => a.name.localeCompare(b.name))
    }, [tags, query, field, type])
    const totalPages = Math.ceil(filtered.length / PAGE_SIZE)
    useEffect(() => setPage(0), [query, field, type])
    // A save can shrink the filtered list below the current page
    useEffect(() => {
        if (page > 0 && page >= totalPages) setPage(Math.max(0, totalPages - 1))
    }, [page, totalPages])

    // Type names of the tags too, so a tag whose type was deactivated can still be found
    const typeNames = useMemo(() => [...new Set([
        ...tagTypes.filter((entry) => !field || entry.field === field).map((entry) => entry.name),
        ...tags.filter((tag) => !field || tag.field === field).map((tag) => tag.type),
    ])].sort((a, b) => a.localeCompare(b)), [tagTypes, tags, field])

    return (
        <div className="tag-manager">
            <div className="materials-heading mb-8">
                <div>
                    <p className="eyebrow">Administration</p>
                    <h2>Manage tags</h2>
                    <p>Rename approved tags or change their type. The field follows the type. Contributions that no longer
                        meet the tag rules are hidden as “Needs fixing” until their authors update them.</p>
                </div>
            </div>

            <div className="tag-manager__filters" role="search" aria-label="Filter tags">
                <label>Name
                    <input type="search" value={query} placeholder="Name or alias" onChange={(event) => setQuery(event.target.value)}/>
                </label>
                <label>Field
                    <select value={field} onChange={(event) => {
                        setField(event.target.value as TagField | '')
                        setType('')
                    }}>
                        <option value="">All fields</option>
                        {FIELDS.map((entry) => <option key={entry} value={entry}>{FIELD_LABELS[entry]}</option>)}
                    </select>
                </label>
                <label>Type
                    <select value={type} onChange={(event) => setType(event.target.value)}>
                        <option value="">All types</option>
                        {typeNames.map((name) => <option key={name} value={name}>{name}</option>)}
                    </select>
                </label>
            </div>

            <p className="tag-manager__count" aria-live="polite">{filtered.length === 1 ? '1 tag' : `${filtered.length} tags`}</p>
            {filtered.length === 0 ? <p className="empty-state">No approved tags match these filters.</p> : null}
            <div>
                {filtered.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE).map((tag) => (
                    <TagRow key={tag.id} tag={tag} tagTypes={tagTypes} onCheck={onCheck} onSave={onSave}/>
                ))}
            </div>
            <Pagination currentPage={page} totalPages={totalPages} onPageChange={setPage}/>
        </div>
    )
}

type RowState =
    | {step: 'idle'}
    | {step: 'checking'}
    | {step: 'confirm', affected: number}
    | {step: 'saving'}

function TagRow({tag, tagTypes, onCheck, onSave}: {tag: ZitounaTag} & Omit<TagManagerProps, 'tags'>) {
    const currentTypeId = tagTypes.find((entry) => entry.field === tag.field && entry.name === tag.type)?.id
    const [name, setName] = useState(tag.name)
    const [field, setField] = useState<TagField>(tag.field)
    const [typeId, setTypeId] = useState(currentTypeId ? String(currentTypeId) : '')
    const [state, setState] = useState<RowState>({step: 'idle'})
    const [error, setError] = useState<string | null>(null)
    const [saved, setSaved] = useState<string | null>(null)

    // Subtopics hang under a topic, so they can't change field and nothing else can become one (as in merges)
    const fields = tag.field === 'SUBTOPIC' ? ['SUBTOPIC' as TagField] : FIELDS.filter((entry) => entry !== 'SUBTOPIC')
    const types = tagTypes.filter((entry) => entry.field === field)
    const dirty = name.trim() !== tag.name || typeId !== (currentTypeId ? String(currentTypeId) : '')
    const busy = state.step === 'checking' || state.step === 'saving'
    const inputId = `tag-manager-${tag.id}`

    const change = () => {
        setError(null)
        setSaved(null)
        if (state.step === 'confirm') setState({step: 'idle'})
    }

    const save = async () => {
        setState({step: 'saving'})
        try {
            const needsFixing = await onSave(tag, name.trim(), Number(typeId))
            setSaved(needsFixing === 0 ? 'Saved.'
                : `Saved. ${needsFixing === 1 ? '1 contribution now needs' : `${needsFixing} contributions now need`} fixing.`)
            setState({step: 'idle'})
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to save the tag.'))
            setState({step: 'idle'})
        }
    }

    return (
        <form className="review-card tag-manager__row" aria-label={`Edit ${tag.name}`} onSubmit={async (event) => {
            event.preventDefault()
            if (state.step === 'confirm') {
                await save()
                return
            }
            setError(null)
            setSaved(null)
            setState({step: 'checking'})
            try {
                const affected = await onCheck(tag, name.trim(), Number(typeId))
                if (affected > 0) setState({step: 'confirm', affected})
                else await save()
            } catch (reason) {
                setError(getApiErrorMessage(reason, 'Unable to check this change.'))
                setState({step: 'idle'})
            }
        }}>
            <small>{FIELD_LABELS[tag.field]} · {tag.type}{tag.parentName ? ` · in ${tag.parentName}` : ''}</small>
            <div className="tag-manager__fields">
                <label htmlFor={`${inputId}-name`}>Name
                    <input id={`${inputId}-name`} required maxLength={120} value={name} disabled={busy}
                           onChange={(event) => {
                               setName(event.target.value)
                               change()
                           }}/>
                </label>
                <label htmlFor={`${inputId}-field`}>Field
                    <select id={`${inputId}-field`} value={field} disabled={busy || fields.length === 1}
                            onChange={(event) => {
                                const next = event.target.value as TagField
                                setField(next)
                                const original = next === tag.field && currentTypeId ? String(currentTypeId) : ''
                                setTypeId(original)
                                change()
                            }}>
                        {fields.map((entry) => <option key={entry} value={entry}>{FIELD_LABELS[entry]}</option>)}
                    </select>
                </label>
                <label htmlFor={`${inputId}-type`}>Type
                    <select id={`${inputId}-type`} required value={typeId} disabled={busy}
                            onChange={(event) => {
                                setTypeId(event.target.value)
                                change()
                            }}>
                        <option value="" disabled>{field === tag.field && !currentTypeId ? `${tag.type} (inactive)` : 'Choose a type'}</option>
                        {types.map((entry) => <option key={entry.id} value={entry.id}>{entry.name}</option>)}
                    </select>
                </label>
                {state.step === 'confirm' ? null : (
                    <button type="submit" disabled={busy || !dirty || !name.trim() || !typeId}>
                        {state.step === 'saving' ? 'Saving…' : state.step === 'checking' ? 'Checking…' : 'Save'}
                    </button>
                )}
            </div>
            {state.step === 'confirm' ? (
                <div className="tag-manager__confirm">
                    <p className="form-error" role="alert">
                        {state.affected === 1 ? '1 published contribution' : `${state.affected} published contributions`} will
                        no longer meet the tag rules. {state.affected === 1 ? 'It' : 'They'} will be hidden as “Needs fixing”
                        until {state.affected === 1 ? 'its author updates it' : 'their authors update them'}.
                    </p>
                    <div>
                        <button type="submit" className="danger">Save anyway</button>
                        <button type="button" onClick={() => setState({step: 'idle'})}>Cancel</button>
                    </div>
                </div>
            ) : null}
            {error ? <p className="form-error" role="alert">{error}</p> : null}
            {saved ? <p role="status">{saved}</p> : null}
        </form>
    )
}
