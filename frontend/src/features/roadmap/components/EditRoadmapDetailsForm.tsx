import { useState } from 'react'

import { buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem } from '../../../components/TagAutocomplete'
import { getApiErrorMessage } from '../../../lib/apiClient'
import { updateRoadmap } from '../api/roadmapApi'
import { MAX_DESCRIPTION } from '../limits'
import type { RoadmapGraphResponseDto, RoadmapResponseDto } from '../types'
import { CharacterCount } from './CharacterCount'

import '../roadmap.css'

interface EditRoadmapDetailsFormProps {
  graph: RoadmapGraphResponseDto
  onSaved: (updated: RoadmapResponseDto) => void
  onCancel: () => void
}

export function EditRoadmapDetailsForm({ graph, onSaved, onCancel }: EditRoadmapDetailsFormProps) {
  const [description, setDescription] = useState(graph.description ?? '')
  const [selectedTags, setSelectedTags] = useState<TagItem[]>(() => orderInstitutions(graph.tagItems ?? [], graph.institutionOrder))
  const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
  const [tagProblems, setTagProblems] = useState<string[]>([])
  const hasNoTags = selectedTags.length === 0 && tagProposals.length === 0
  const [isSaving, setIsSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const length = description.trim().length
  const isTooLong = length > MAX_DESCRIPTION

  const handleSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (isTooLong || tagProblems.length > 0 || hasNoTags) return
    setError(null)
    setIsSaving(true)

    try {
      onSaved(await updateRoadmap(graph.roadmapId, {
        description: description.trim(),
        tagSelection: buildTagSelection(selectedTags, tagProposals),
      }))
    } catch (saveError) {
      setError(getApiErrorMessage(saveError, 'Unable to save the roadmap details.'))
      setIsSaving(false)
    }
  }

  return (
    <form aria-label="Edit roadmap details" className="roadmap-card mb-4 flex flex-col gap-4 p-4 sm:p-6" onSubmit={handleSubmit}>
      <label className="flex flex-col gap-2">
        <span className="text-sm font-bold">Description</span>
        <textarea
          autoFocus
          aria-label="Description"
          value={description}
          onChange={(event) => setDescription(event.target.value)}
          rows={4}
          aria-invalid={isTooLong}
          aria-describedby="roadmap-details-count"
          className="roadmap-field"
        />
        <CharacterCount id="roadmap-details-count" length={length} max={MAX_DESCRIPTION} />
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

      {error ? <p role="alert" className="form-error">{error}</p> : null}

      <p className="roadmap-muted text-xs">
        {graph.moderationStatus === 'APPROVED' || graph.pendingRevision
          ? 'Readers keep seeing the approved version until an administrator approves your changes.'
          : 'Saving sends the roadmap back for approval. Until then only you and administrators can see it.'}
      </p>
      <div className="flex flex-wrap items-center gap-4">
        <button
          type="submit"
          disabled={isSaving || isTooLong || tagProblems.length > 0 || hasNoTags}
          className="button button--gold disabled:cursor-not-allowed disabled:opacity-50"
        >
          {isSaving ? 'Saving…' : 'Save details'}
        </button>
        <button type="button" onClick={onCancel} className="roadmap-link">
          Cancel
        </button>
      </div>
    </form>
  )
}
