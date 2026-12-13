import { useState } from 'react'

import { buildTagSelection, TagAutocomplete, type TagItem, type TagProposalItem } from '../../../components/TagAutocomplete'
import { getApiErrorMessage } from '../../../lib/apiClient'
import { createRoadmap } from '../api/roadmapApi'
import { MAX_DESCRIPTION } from '../limits'
import type { RoadmapCreateDto } from '../types'
import { CharacterCount } from './CharacterCount'

interface CreateRoadmapFormProps {
  onCreated?: (roadmapId: number) => void
}

export function CreateRoadmapForm({ onCreated }: CreateRoadmapFormProps) {
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [selectedTags, setSelectedTags] = useState<TagItem[]>([])
  const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
  const [tagProblems, setTagProblems] = useState<string[]>([])
  const hasNoTags = selectedTags.length === 0 && tagProposals.length === 0
  const [isSaving, setIsSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const descriptionLength = description.trim().length
  const isTooLong = descriptionLength > MAX_DESCRIPTION

  const handleSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setError(null)

    const payload: RoadmapCreateDto = {
      title: title.trim(),
      description: description.trim() || null,
      tagSelection: buildTagSelection(selectedTags, tagProposals),
    }

    if (!payload.title) {
      setError('Roadmap title cannot be empty.')
      return
    }
    if (isTooLong) {
      setError(`The description can be at most ${MAX_DESCRIPTION.toLocaleString('en-US')} characters.`)
      return
    }

    setIsSaving(true)

    try {
      const created = await createRoadmap(payload)
      setTitle('')
      setDescription('')
      setSelectedTags([])
      setTagProposals([])
      onCreated?.(created.id)
    } catch (submissionError) {
      setError(getApiErrorMessage(submissionError, 'Unable to create roadmap.'))
    } finally {
      setIsSaving(false)
    }
  }

  return (
      <section className="rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/80">
        <h2 className="text-xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
          Create roadmap
        </h2>
        <p className="mt-1 text-sm text-slate-500 dark:text-zinc-400">
          You start with one main node, then build the graph around it.
        </p>

        <form className="mt-4 space-y-4" onSubmit={handleSubmit}>
          <label className="block space-y-2">
          <span className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-zinc-400">
            Title
          </span>
            <input
                type="text"
                value={title}
                onChange={(event) => setTitle(event.target.value)}
                placeholder="e.g. Frontend Foundations"
                className="w-full rounded-xl border border-gray-200 bg-white px-4 py-2.5 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400) dark:focus:ring-(--gold-500)/20"
            />
          </label>

          <label className="block space-y-2">
          <span className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-zinc-400">
            Description
          </span>
            <textarea
                value={description}
                onChange={(event) => setDescription(event.target.value)}
                rows={6}
                placeholder="Describe the path and goals..."
                aria-label="Description"
                aria-invalid={isTooLong}
                aria-describedby="roadmap-description-count"
                className="min-h-36 w-full rounded-xl border border-gray-200 bg-white px-4 py-3 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-(--gold-500) focus:ring-2 focus:ring-(--gold-500)/20 dark:border-zinc-800 dark:bg-zinc-950 dark:text-zinc-100 dark:focus:border-(--gold-400) dark:focus:ring-(--gold-500)/20"
            />
            <CharacterCount id="roadmap-description-count" length={descriptionLength} max={MAX_DESCRIPTION} />
          </label>

          <TagAutocomplete
              selectedTags={selectedTags}
              onChange={setSelectedTags}
              proposals={tagProposals}
              onProposalsChange={setTagProposals}
              allowProposals
              checkRules
              onRuleProblemsChange={setTagProblems}
              placeholder="Search tags (e.g. Computer Science)..."
          />

          {error ? (
              <p className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200">
                {error}
              </p>
          ) : null}

          <button
              type="submit"
              disabled={isSaving || tagProblems.length > 0 || hasNoTags}
              className="button button--gold disabled:cursor-not-allowed disabled:opacity-50"
          >
            {isSaving ? 'Creating…' : 'Create roadmap'}
          </button>
        </form>
      </section>
  )
}