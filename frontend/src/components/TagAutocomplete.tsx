import { useState, useEffect, useId, useRef } from 'react'
import { getTags, getTagTypes, TAGS_UPDATED_EVENT } from '../features/zitouna/api'
import type { TagTypeDefinition } from '../features/zitouna/types'

export type TagField = 'INSTITUTION' | 'PROGRAM' | 'TOPIC' | 'SUBTOPIC'

export interface TagItem {
    id: number
    name: string
    field?: TagField
    parentId?: number | null
    status?: 'PROPOSED' | 'APPROVED' | 'REJECTED'
}

export interface TagProposalItem {
    name: string
    field: TagField
    typeId?: number
    parentId?: number | null
}

const typeGroups: { field: TagField; label: string }[] = [
    { field: 'INSTITUTION', label: 'Institution' },
    { field: 'PROGRAM', label: 'Program / position' },
    { field: 'TOPIC', label: 'Topic' },
    { field: 'SUBTOPIC', label: 'Subtopic' },
]

interface TagAutocompleteProps {
    selectedTags: TagItem[]
    onChange: (tags: TagItem[]) => void
    availableTags?: TagItem[]
    field?: TagField
    proposals?: TagProposalItem[]
    onProposalsChange?: (proposals: TagProposalItem[]) => void
    allowProposals?: boolean
    placeholder?: string
    label?: string
}

export function TagAutocomplete({
                                    selectedTags,
                                    onChange,
                                    availableTags,
                                    field,
                                    proposals = [],
                                    onProposalsChange,
                                    allowProposals = false,
                                    placeholder = 'Type to search existing tags...',
                                    label = 'Tags',
                                }: TagAutocompleteProps) {
    const [loadedTags, setLoadedTags] = useState<TagItem[]>([])
    const [hasLoadedTags, setHasLoadedTags] = useState(false)
    const [tagInput, setTagInput] = useState('')
    const [isDropdownOpen, setIsDropdownOpen] = useState(false)
    const [tagTypes, setTagTypes] = useState<TagTypeDefinition[]>([])
    const [proposalTypeId, setProposalTypeId] = useState('')
    const [proposalParentId, setProposalParentId] = useState('')
    const dropdownId = useId()
    const containerRef = useRef<HTMLDivElement>(null)
    const inputRef = useRef<HTMLInputElement>(null)

    useEffect(() => {
        if (availableTags) return
        let active = true
        const loadTags = () => {
            Promise.all([getTags(), getTags(undefined, 'PROPOSED')])
                .then(([approved, proposed]) => {
                    const data = [...approved, ...proposed.filter((tag) => !approved.some((a) => a.id === tag.id))]
                    if (active) setLoadedTags(data)
                })
                .catch((err) => console.error('Failed to load tags', err))
                .finally(() => {
                    if (active) setHasLoadedTags(true)
                })
        }

        loadTags()
        window.addEventListener(TAGS_UPDATED_EVENT, loadTags)
        return () => {
            active = false
            window.removeEventListener(TAGS_UPDATED_EVENT, loadTags)
        }
    }, [availableTags])

    useEffect(() => {
        const closeOnOutsideClick = (event: PointerEvent) => {
            if (!containerRef.current?.contains(event.target as Node)) setIsDropdownOpen(false)
        }
        document.addEventListener('pointerdown', closeOnOutsideClick)
        return () => document.removeEventListener('pointerdown', closeOnOutsideClick)
    }, [])

    const canPropose = allowProposals && !!onProposalsChange
    useEffect(() => {
        if (!canPropose) return
        let active = true
        getTagTypes()
            .then((types) => {
                if (active) setTagTypes(types)
            })
            .catch((err) => console.error('Failed to load tag types', err))
        return () => {
            active = false
        }
    }, [canPropose])

    // A topic type is preselected until the member picks one
    const proposalType = tagTypes.find((type) => type.id === Number(proposalTypeId))
        ?? tagTypes.find((type) => type.field === 'TOPIC')
        ?? tagTypes[0]
    const proposalField = proposalType?.field

    // Filter available tags matching user input, excluding already selected tag IDs
    const tags = availableTags ?? loadedTags
    const filteredTags = tags.filter(
        (tag) =>
            (!field || tag.field === field) &&
            tag.name.toLowerCase().includes(tagInput.toLowerCase()) &&
            !selectedTags.some((selected) => selected.id === tag.id)
    )
    const topicParents = tags.filter((tag) => tag.field === 'TOPIC'
        || (tag.field === 'SUBTOPIC' && tags.some((parent) => parent.id === tag.parentId && parent.field === 'TOPIC')))
    const proposalAlreadyExists = tags.some((tag) => tag.name.trim().toLocaleLowerCase() === tagInput.trim().toLocaleLowerCase()
        && tag.field === proposalField
        && (proposalField !== 'SUBTOPIC' || tag.parentId === Number(proposalParentId)))
    // Only offer a proposal when the autocomplete has no suggestions for the input (and tags have finished loading)
    const showProposalPanel = canPropose && !!tagInput.trim()
        && (availableTags !== undefined || hasLoadedTags) && filteredTags.length === 0

    const addTag = (tagToAdd: TagItem) => {
        onChange([...selectedTags, tagToAdd])
        setTagInput('')
        inputRef.current?.focus()
        setIsDropdownOpen(false)
    }

    const removeTag = (tagIdToRemove: number) => {
        onChange(selectedTags.filter((tag) => tag.id !== tagIdToRemove))
    }

    const addProposal = () => {
        const name = tagInput.trim()
        if (!name || !onProposalsChange || !proposalType || proposalAlreadyExists) return
        if (proposalField === 'SUBTOPIC' && !proposalParentId) return
        if (proposals.some((proposal) => proposal.name.trim().toLocaleLowerCase() === name.toLocaleLowerCase()
            && proposal.field === proposalType.field && (proposal.parentId ?? null) === (proposalField === 'SUBTOPIC' ? Number(proposalParentId) : null))) return
        onProposalsChange([...proposals, {
            name,
            field: proposalType.field,
            typeId: proposalType.id,
            parentId: proposalField === 'SUBTOPIC' ? Number(proposalParentId) : null,
        }])
        setTagInput('')
        setProposalParentId('')
        setIsDropdownOpen(false)
    }

    return (
        <div ref={containerRef} className="relative space-y-2">
            {label && (
                <label className="block text-sm font-medium text-slate-700 dark:text-zinc-300">
                    {label}
                </label>
            )}

            {/* Selected Tags Pills */}
            <div className="flex flex-wrap gap-2 mb-2">
                {selectedTags.map((tag) => (
                    <span
                        key={tag.id}
                        className={tag.status === 'PROPOSED' ? 'tag-pill tag-pill--proposed' : 'tag-pill'}
                    >
            #{tag.name}
                        <button
                            type="button"
                            onClick={() => removeTag(tag.id)}
                            className="cursor-pointer hover:opacity-70"
                            aria-label={`Remove tag ${tag.name}`}
                        >
              ×
            </button>
          </span>
                ))}
                {proposals.map((proposal, index) => (
                    <span
                        key={`${proposal.field}-${proposal.parentId ?? 'root'}-${proposal.name}-${index}`}
                        className="tag-pill tag-pill--proposed"
                    >
                        {proposal.name} · proposed
                        <button
                            type="button"
                            onClick={() => onProposalsChange?.(proposals.filter((_, proposalIndex) => proposalIndex !== index))}
                            className="cursor-pointer hover:opacity-70"
                            aria-label={`Remove proposed tag ${proposal.name}`}
                        >×</button>
                    </span>
                ))}
            </div>

            {/* Input Field */}
            <input
                ref={inputRef}
                type="text"
                value={tagInput}
                onChange={(e) => {
                    setTagInput(e.target.value)
                    setIsDropdownOpen(true)
                }}
                onFocus={() => setIsDropdownOpen(true)}
                aria-label={label ? `${label} search` : placeholder}
                aria-expanded={isDropdownOpen}
                aria-controls={dropdownId}
                aria-autocomplete="list"
                role="combobox"
                onKeyDown={(event) => {
                    if (event.key === 'Escape') setIsDropdownOpen(false)
                    if (event.key === 'ArrowDown' && filteredTags.length > 0) {
                        event.preventDefault()
                        setIsDropdownOpen(true)
                        document.getElementById(dropdownId)?.querySelector<HTMLElement>('[role="option"]')?.focus()
                    }
                }}
                placeholder={placeholder}
                className="w-full rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm text-slate-900 outline-none transition focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400)"
            />

            {/* Dropdown Options */}
            {isDropdownOpen && filteredTags.length > 0 && (
                <ul id={dropdownId} role="listbox" className="absolute z-10 mt-1 max-h-40 w-full overflow-auto rounded-xl border border-gray-200 bg-white py-1 shadow-lg dark:border-zinc-800 dark:bg-zinc-900">
                    {filteredTags.map((tag, index) => (
                        <li
                            key={tag.id}
                            role="option"
                            aria-selected="false"
                            tabIndex={0}
                            onClick={() => addTag(tag)}
                            onKeyDown={(event) => {
                                if (event.key === 'Enter' || event.key === ' ') {
                                    event.preventDefault()
                                    addTag(tag)
                                } else if (event.key === 'Escape') {
                                    setIsDropdownOpen(false)
                                    inputRef.current?.focus()
                                } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                                    event.preventDefault()
                                    const options = Array.from(document.getElementById(dropdownId)?.querySelectorAll<HTMLElement>('[role="option"]') ?? [])
                                    const nextIndex = index + (event.key === 'ArrowDown' ? 1 : -1)
                                    if (nextIndex >= 0 && nextIndex < options.length) options[nextIndex].focus()
                                    else if (event.key === 'ArrowUp' && nextIndex < 0) inputRef.current?.focus()
                                }
                            }}
                            className="cursor-pointer px-4 py-2 text-sm text-slate-700 hover:bg-(--gold-500)/10 dark:text-zinc-200 dark:hover:bg-zinc-800"
                        >
                            #{tag.name}{tag.status === 'PROPOSED' ? ' (proposed)' : ''}
                        </li>
                    ))}
                </ul>
            )}
            {showProposalPanel ? (
                <div className="space-y-2 rounded-xl border border-sky-200 bg-sky-50 p-3 dark:border-sky-900/60 dark:bg-sky-950/30">
                    <p className="text-xs text-slate-600 dark:text-zinc-300">Can’t find this tag? Propose it with your submission.</p>
                    <div className="flex flex-wrap gap-2">
                        <select
                            aria-label="Proposed tag type"
                            value={proposalType?.id ?? ''}
                            onChange={(event) => {
                                setProposalTypeId(event.target.value)
                                setProposalParentId('')
                            }}
                            className="rounded-lg border border-slate-200 bg-white px-2 py-1 text-sm dark:border-zinc-700 dark:bg-zinc-900"
                        >
                            {typeGroups.map((group) => {
                                const types = tagTypes.filter((type) => type.field === group.field)
                                return types.length > 0 ? (
                                    <optgroup key={group.field} label={group.label}>
                                        {types.map((type) => <option key={type.id} value={type.id}>{type.name}</option>)}
                                    </optgroup>
                                ) : null
                            })}
                        </select>
                        {proposalField === 'SUBTOPIC' ? (
                            <select
                                aria-label="Proposed subtopic parent"
                                required
                                value={proposalParentId}
                                onChange={(event) => setProposalParentId(event.target.value)}
                                className="rounded-lg border border-slate-200 bg-white px-2 py-1 text-sm dark:border-zinc-700 dark:bg-zinc-900"
                            >
                                <option value="">Choose an approved topic or subtopic</option>
                                {topicParents.map((parent) => <option key={parent.id} value={parent.id}>{parent.name}</option>)}
                            </select>
                        ) : null}
                        <button
                            type="button"
                            disabled={!proposalType || proposalAlreadyExists || (proposalField === 'SUBTOPIC' && !proposalParentId)}
                            onClick={addProposal}
                            className="rounded-lg bg-sky-700 px-3 py-1 text-sm font-medium text-white disabled:cursor-not-allowed disabled:opacity-50"
                        >Propose “{tagInput.trim()}”</button>
                    </div>
                    {proposalAlreadyExists ? <p className="text-xs text-rose-700 dark:text-rose-300">An approved tag with this name already exists.</p> : null}
                </div>
            ) : null}
        </div>
    )
}