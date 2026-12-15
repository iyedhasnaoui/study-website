import {type FormEvent, useState} from 'react'
import {buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem} from '../../../components/TagAutocomplete'
import {RoadmapAutocomplete} from '../../../components/RoadmapAutocomplete'
import {getApiErrorMessage} from '../../../lib/apiClient'
import {updateLearningMaterial} from '../api'
import type {LearningMaterial} from '../types'

import '../../roadmap/roadmap.css'

/** The type the server expects for a file (it checks the content too). */
const fileType = (file: File) => file.type === 'application/pdf' ? 'PDF' : file.type.startsWith('audio/') ? 'AUDIO' : 'VIDEO'

/** The owner's edit of a material's details and tags, optionally with a replacement file. */
export function MaterialEditForm({material, onSaved, onCancel}: {
    material: LearningMaterial
    onSaved: (updated: LearningMaterial) => void
    onCancel: () => void
}) {
    const [form, setForm] = useState({
        title: material.title,
        description: material.description ?? '',
        gradeNote: material.gradeNote ?? '',
        solutionApproach: material.solutionApproach ?? '',
        methodUsed: material.methodUsed ?? '',
        roadmapFollowed: material.roadmapFollowed ?? '',
    })
    const [tags, setTags] = useState<TagItem[]>(() => orderInstitutions(material.tags, material.institutionOrder))
    const [proposals, setProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    const [file, setFile] = useState<File | null>(null)
    // Changing the key empties the native file input when the member keeps the current file.
    const [fileInputKey, setFileInputKey] = useState(0)
    const [saving, setSaving] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const isPublished = material.moderationStatus === 'APPROVED' || material.pendingRevision

    const submit = async (event: FormEvent) => {
        event.preventDefault()
        setSaving(true)
        setError(null)
        try {
            onSaved(await updateLearningMaterial(material.id, {
                ...form,
                title: form.title.trim(),
                gradeNote: form.gradeNote.trim(),
                type: file ? fileType(file) : material.type,
                tags: buildTagSelection(tags, proposals),
            }, file))
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to save the changes.'))
            setSaving(false)
        }
    }

    return (
        <form className="material-form" aria-label="Edit material details" onSubmit={submit}>
            <label>Title<input required maxLength={200} value={form.title} onChange={(event) => setForm({...form, title: event.target.value})} /></label>
            <label className="material-form__wide">Description<textarea rows={4} maxLength={5000} value={form.description} onChange={(event) => setForm({...form, description: event.target.value})} /></label>
            <label>Your grade in the subject<input inputMode="decimal" value={form.gradeNote} onChange={(event) => setForm({...form, gradeNote: event.target.value})} placeholder="Optional — 1.0 to 4.0, e.g. 1.7" /></label>
            <label>How you got to the solution<input maxLength={3000} value={form.solutionApproach} onChange={(event) => setForm({...form, solutionApproach: event.target.value})} /></label>
            <label>Method used<input maxLength={3000} value={form.methodUsed} onChange={(event) => setForm({...form, methodUsed: event.target.value})} /></label>
            <RoadmapAutocomplete value={form.roadmapFollowed} onChange={(roadmapFollowed) => setForm({...form, roadmapFollowed})} />
            <div className="material-form__wide">
                <TagAutocomplete selectedTags={tags} onChange={setTags} proposals={proposals}
                                 onProposalsChange={setProposals} allowProposals checkRules
                                 onRuleProblemsChange={setTagProblems} placeholder="Add relevant tags..." />
            </div>
            <div className="material-form__wide file-field material-file-replace">
                <p className="material-file-replace__current">
                    <span>Current file</span>
                    <strong>{material.originalFilename || 'Unnamed file'}</strong>
                    {material.pendingFile ? <em>Awaiting approval</em> : null}
                </p>
                <label>Replace file
                    <input key={fileInputKey} type="file" accept="application/pdf,audio/*,video/*"
                           onChange={(event) => setFile(event.target.files?.[0] ?? null)} />
                </label>
                {file ? (
                    <button type="button" className="roadmap-link" onClick={() => { setFile(null); setFileInputKey((key) => key + 1) }}>
                        Keep current file
                    </button>
                ) : null}
            </div>
            {error ? <p role="alert" className="form-error material-form__wide">{error}</p> : null}
            <p className="roadmap-muted material-form__wide text-xs">
                {isPublished
                    ? 'Readers keep seeing the approved version (and file) until an administrator approves your changes.'
                    : 'Saving sends the material back for approval.'}
            </p>
            <div className="material-form__wide flex flex-wrap items-center gap-4">
                <button className="button button--gold disabled:cursor-not-allowed disabled:opacity-50" disabled={saving || tagProblems.length > 0 || (tags.length === 0 && proposals.length === 0)} type="submit">{saving ? 'Saving…' : 'Send for approval'}</button>
                <button type="button" className="roadmap-link" onClick={onCancel}>Cancel</button>
            </div>
        </form>
    )
}
