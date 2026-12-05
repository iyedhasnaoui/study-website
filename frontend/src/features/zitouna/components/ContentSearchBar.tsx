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
    /** True when a filter outside this component is active, so that "Clear filters" is offered. */
    hasExtraFilters?: boolean
    onClear?: () => void
    children?: ReactNode
}

export function ContentSearchBar({filters, tags, eyebrow, heading, label, className = '', hasExtraFilters = false, onClear, children}: ContentSearchBarProps) {
    const {queryDraft, setQueryDraft, query, setQuery, tagIds, setTagIds, filtersOpen, setFiltersOpen, clear} = filters

    return (
        <section className={`zitouna-global-filters ${className}`} aria-label={label}>
            <div className="zitouna-global-filters__heading">
                <div>
                    <p className="eyebrow">{eyebrow}</p>
                    <h2>{heading}</h2>
                </div>
                {query || queryDraft || tagIds.length > 0 || hasExtraFilters ? (
                    <button
                        type="button"
                        onClick={() => {
                            clear()
                            onClear?.()
                        }}
                    >
                        Clear filters
                    </button>
                ) : null}
            </div>
            <form className="zitouna-search" role="search" onSubmit={(event) => {
                event.preventDefault()
                setQuery(queryDraft.trim())
            }}>
                <span aria-hidden="true">⌕</span>
                <input
                    value={queryDraft}
                    onChange={(event) => setQueryDraft(event.target.value)}
                    placeholder="Search titles and descriptions..."
                    aria-label="Search titles and descriptions"
                />
                <button type="button" aria-expanded={filtersOpen} aria-controls="zitouna-tag-filters"
                        onClick={() => setFiltersOpen((open) => !open)}>
                    Filter{tagIds.length > 0 ? ` (${tagIds.length})` : ''}
                </button>
                <button type="submit">Search</button>
            </form>
            <div id="zitouna-tag-filters" className="zitouna-tag-filters" hidden={!filtersOpen}>
                <TagFilterFields tags={tags} selectedTagIds={tagIds} onChange={setTagIds}/>
            </div>
            {children}
        </section>
    )
}
