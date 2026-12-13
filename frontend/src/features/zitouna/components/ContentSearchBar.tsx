import type {ReactNode} from 'react'
import type {TagItem} from '../../../components/TagAutocomplete'
import {TagFilterFields} from '../../../components/TagFilterFields'
import type {ContentFilters} from '../hooks/useContentFilters'

interface ContentSearchBarProps {
    filters: ContentFilters
    tags: TagItem[]
    eyebrow: string
    heading: string
    label: string
    className?: string
    /** One low row without the heading: the glyph submits and a funnel icon opens the tag filters. */
    compact?: boolean
    /** True when a filter outside this component is active, so that "Clear filters" is offered. */
    hasExtraFilters?: boolean
    onClear?: () => void
    children?: ReactNode
}

function FunnelIcon() {
    return (
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2"
             strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
            <path d="M3 5h18l-7 8.5V19l-4 2v-7.5L3 5z"/>
        </svg>
    )
}

export function ContentSearchBar({filters, tags, eyebrow, heading, label, className = '', compact = false, hasExtraFilters = false, onClear, children}: ContentSearchBarProps) {
    const {queryDraft, setQueryDraft, query, setQuery, tagIds, setTagIds, filtersOpen, setFiltersOpen, clear} = filters
    const canClear = Boolean(query || queryDraft || tagIds.length > 0 || hasExtraFilters)
    const clearButton = canClear ? (
        <button
            type="button"
            className={compact ? 'zitouna-search__clear' : undefined}
            onClick={() => {
                clear()
                onClear?.()
            }}
        >
            Clear filters
        </button>
    ) : null

    return (
        <section className={`zitouna-global-filters${compact ? ' zitouna-global-filters--compact' : ''} ${className}`} aria-label={label}>
            <div className="zitouna-global-filters__collapse" inert={compact}>
                <div>
                    <div className="zitouna-global-filters__heading">
                        <div>
                            <p className="eyebrow">{eyebrow}</p>
                            <h2>{heading}</h2>
                        </div>
                        {compact ? null : clearButton}
                    </div>
                </div>
            </div>
            <form className="zitouna-search" role="search" onSubmit={(event) => {
                event.preventDefault()
                setQuery(queryDraft.trim())
            }}>
                {compact ? (
                    <button type="submit" className="zitouna-search__icon zitouna-search__glyph" aria-label="Search">
                        <span aria-hidden="true">⌕</span>
                    </button>
                ) : <span aria-hidden="true">⌕</span>}
                <input
                    value={queryDraft}
                    onChange={(event) => setQueryDraft(event.target.value)}
                    placeholder="Search titles and descriptions..."
                    aria-label="Search titles and descriptions"
                />
                {compact ? clearButton : null}
                {compact ? (
                    <button type="button" className="zitouna-search__icon" aria-expanded={filtersOpen} aria-controls="zitouna-tag-filters"
                            aria-label={tagIds.length > 0 ? `Filter (${tagIds.length})` : 'Filter'}
                            onClick={() => setFiltersOpen((open) => !open)}>
                        <FunnelIcon/>
                        {tagIds.length > 0 ? <span className="zitouna-search__count" aria-hidden="true">{tagIds.length}</span> : null}
                    </button>
                ) : (
                    <>
                        <button type="button" aria-expanded={filtersOpen} aria-controls="zitouna-tag-filters"
                                onClick={() => setFiltersOpen((open) => !open)}>
                            Filter{tagIds.length > 0 ? ` (${tagIds.length})` : ''}
                        </button>
                        <button type="submit">Search</button>
                    </>
                )}
            </form>
            <div id="zitouna-tag-filters" className="zitouna-tag-filters" hidden={!filtersOpen}>
                <TagFilterFields tags={tags} selectedTagIds={tagIds} onChange={setTagIds}/>
            </div>
            {children}
        </section>
    )
}
