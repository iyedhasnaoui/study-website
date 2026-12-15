import {useState, type FormEvent} from 'react'
import {buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem} from '../../../components/TagAutocomplete'
import {RoadmapAutocomplete} from '../../../components/RoadmapAutocomplete'
import {getApiErrorMessage} from '../../../lib/apiClient'
import type {ModerationQueueItem} from '../types'

export function QueueEditForm({item, onSave, onCancel}: {
    item: ModerationQueueItem
    onSave: (payload: Record<string, unknown>) => Promise<void>
    onCancel: () => void
}) {
    const d = item.details
    const str = (v: unknown): string => (v == null ? '' : String(v))
    const [form, setForm] = useState({
        title: item.title,
        text: str(item.area === 'FORUM' ? d.content : d.description),
        gradeNote: str(d.grade),
        solutionApproach: str(d.solutionApproach),
        methodUsed: str(d.method),
        roadmapFollowed: str(d.roadmap),
    })
    const [tags, setTags] = useState<TagItem[]>(() => orderInstitutions(
        Array.isArray(d.tagItems) ? (d.tagItems as TagItem[]) : [],
        Array.isArray(d.institutionOrder) ? (d.institutionOrder as number[]) : undefined))
    const [proposals, setProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    const [error, setError] = useState<string | null>(null)
    const [saving, setSaving] = useState(false)

    const submit = async (event: FormEvent) => {
        event.preventDefault()
        setSaving(true)
        setError(null)
        const tagSelection = buildTagSelection(tags, proposals)
        const payload = item.area === 'FORUM'
            ? {title: form.title, content: form.text, tagSelection}
            : item.area === 'ROADMAP'
                ? {title: form.title, description: form.text, tagSelection}
                : {
                    title: form.title, description: form.text, type: d.type, gradeNote: form.gradeNote.trim(),
                    solutionApproach: form.solutionApproach, methodUsed: form.methodUsed,
                    roadmapFollowed: form.roadmapFollowed, tags: tagSelection,
                }
        try {
            await onSave(payload)
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to save the changes.'))
            setSaving(false)
        }
    }

    return (
        <form className="material-form w-full" onSubmit={submit}>
            <label>Title<input required value={form.title} onChange={(event) => setForm({...form, title: event.target.value})} /></label>
            <label className="material-form__wide">{item.area === 'FORUM' ? 'Content' : 'Description'}<textarea rows={4} value={form.text} onChange={(event) => setForm({...form, text: event.target.value})} /></label>
            {item.area === 'LEARNING_MATERIAL' ? (
                <>
                    <label>Grade<input inputMode="decimal" value={form.gradeNote} onChange={(event) => setForm({...form, gradeNote: event.target.value})} /></label>
                    <label>How the solution was reached<input value={form.solutionApproach} onChange={(event) => setForm({...form, solutionApproach: event.target.value})} /></label>
                    <label>Method used<input value={form.methodUsed} onChange={(event) => setForm({...form, methodUsed: event.target.value})} /></label>
                    <RoadmapAutocomplete value={form.roadmapFollowed} onChange={(roadmapFollowed) => setForm({...form, roadmapFollowed})} />
                </>
            ) : null}
            <div className="material-form__wide">
                <TagAutocomplete selectedTags={tags} onChange={setTags} proposals={proposals}
                                 onProposalsChange={setProposals} allowProposals checkRules
                                 onRuleProblemsChange={setTagProblems} placeholder="Add relevant tags..." />
            </div>
            {error ? <p className="form-error material-form__wide">{error}</p> : null}
            <div className="material-form__wide flex flex-wrap gap-1.5">
                <button className="disabled:cursor-not-allowed disabled:opacity-50" disabled={saving || tagProblems.length > 0 || (tags.length === 0 && proposals.length === 0)} type="submit">{saving ? 'Saving…' : 'Save changes'}</button>
                <button type="button" onClick={onCancel}>Cancel</button>
            </div>
        </form>
    )
}
