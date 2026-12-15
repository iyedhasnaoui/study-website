import {useState, type FormEvent} from 'react'
import {BackLink} from '../../../components/BackLink'
import {MembersContributeNote} from '../../../components/MembersContributeNote'
import {RoadmapAutocomplete} from '../../../components/RoadmapAutocomplete'
import {buildTagSelection, TagAutocomplete, type TagItem, type TagProposalItem, type TagSelection} from '../../../components/TagAutocomplete'
import {getApiErrorMessage} from '../../../lib/apiClient'
import {submitLearningMaterial} from '../api'
import type {LearningMaterial, TagField} from '../types'

// Grade: optional, 1.0–4.0 inclusive, at most one decimal place (mirrors the server-side pattern).
const GRADE_PATTERN = /^(?:[1-3](?:\.\d)?|4(?:\.0)?)$/

function getGradeError(value: string): string | null {
    const grade = value.trim()
    if (grade === '') return null
    return GRADE_PATTERN.test(grade) ? null : 'Grade must be a number between 1.0 and 4.0 with at most one decimal place.'
}

const fields: TagField[] = ['INSTITUTION', 'PROGRAM', 'TOPIC', 'SUBTOPIC']

const emptyForm = {title: '', description: '', gradeNote: '', solutionApproach: '', methodUsed: '', roadmapFollowed: ''}

interface MaterialCreatePageProps {
    selectedTags: TagSelection
    filterTags: TagItem[]
    signedIn: boolean
    canContribute: boolean
    backLabel: string
    onBack: () => void
    onSubmitted: (material: LearningMaterial) => void
}

export default function MaterialCreatePage({
                                               selectedTags,
                                               filterTags,
                                               signedIn,
                                               canContribute,
                                               backLabel,
                                               onBack,
                                               onSubmitted,
                                           }: MaterialCreatePageProps) {
    const [submitting, setSubmitting] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const [file, setFile] = useState<File | null>(null)
    const [formTags, setFormTags] = useState<TagItem[]>([])
    const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    const [form, setForm] = useState(emptyForm)
    // A field the member leaves empty keeps the active filter's tags (see the merge in submit)
    const ruleTags = fields.flatMap((field) => {
        const picked = formTags.filter((tag) => tag.field === field)
        return picked.length > 0 ? picked : filterTags.filter((tag) => tag.field === field)
    })

    const submit = async (event: FormEvent) => {
        event.preventDefault()
        const gradeError = getGradeError(form.gradeNote)
        if (gradeError) {
            setError(gradeError)
            return
        }
        if (!file) {
            setError('Choose a PDF, audio, or video file.')
            return
        }
        setSubmitting(true)
        setError(null)
        const type = file.type === 'application/pdf' ? 'PDF' : file.type.startsWith('audio/') ? 'AUDIO' : 'VIDEO'

        // Only the fields the member filled in replace the filter's (the institutions keep their chosen order)
        const builtTagSelection = Object.fromEntries(
            Object.entries(buildTagSelection(formTags, tagProposals)).filter(([, value]) => value !== undefined))

        // Merge with pre-filtered tagSelection from the Zitouna filter panel (user autocomplete takes precedence)
        const tagPayload = {
            ...selectedTags,
            ...builtTagSelection,
        }

        try {
            const material = await submitLearningMaterial({...form, gradeNote: form.gradeNote.trim(), type, tags: tagPayload}, file)
            onSubmitted(material)
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to submit the material.'))
            setSubmitting(false)
        }
    }

    return (
        <section className="zitouna-workspace zitouna-workspace--single section-shell">
            <div className="discovery-panel">
                <BackLink label={backLabel} onClick={onBack}/>
                <header className="materials-heading materials-heading--compact mb-4">
                    <div>
                        <p className="eyebrow">Learning materials</p>
                        <h2>Upload material</h2>
                        <p>Share a PDF, audio explanation, or video walkthrough. An administrator approves it before it appears.</p>
                    </div>
                </header>

                {!canContribute ? (
                    <MembersContributeNote>
                        {signedIn
                            ? 'Your account can browse every learning material. Ask an administrator for contributor access to share your own.'
                            : 'Use the sign-in button above, then share the materials that helped you.'}
                    </MembersContributeNote>
                ) : (
                    <form className="material-form" onSubmit={submit}>
                        <label>Title<input required maxLength={200} value={form.title} onChange={(event) => setForm({...form, title: event.target.value})}/></label>
                        <label className="material-form__wide">Description<textarea rows={4} value={form.description} onChange={(event) => setForm({...form, description: event.target.value})}/></label>
                        <label>Your grade in the subject<input inputMode="decimal" value={form.gradeNote} onChange={(event) => setForm({...form, gradeNote: event.target.value})} placeholder="Optional — 1.0 to 4.0, e.g. 1.7"/></label>
                        <label>How you got to the solution<input value={form.solutionApproach} onChange={(event) => setForm({...form, solutionApproach: event.target.value})}/></label>
                        <label>Method used<input value={form.methodUsed} onChange={(event) => setForm({...form, methodUsed: event.target.value})}/></label>
                        <RoadmapAutocomplete value={form.roadmapFollowed} onChange={(roadmapFollowed) => setForm({...form, roadmapFollowed})}/>

                        <div className="material-form__wide">
                            <TagAutocomplete
                                selectedTags={formTags}
                                onChange={setFormTags}
                                proposals={tagProposals}
                                onProposalsChange={setTagProposals}
                                allowProposals
                                checkRules
                                ruleTags={ruleTags}
                                onRuleProblemsChange={setTagProblems}
                                placeholder="Add relevant tags..."
                            />
                        </div>

                        <label className="material-form__wide file-field">File<input required type="file" accept="application/pdf,audio/*,video/*" onChange={(event) => setFile(event.target.files?.[0] ?? null)}/></label>
                        {error ? <p className="form-error material-form__wide">{error}</p> : null}
                        <button className="button button--gold material-form__wide disabled:cursor-not-allowed disabled:opacity-50" disabled={submitting || tagProblems.length > 0 || (ruleTags.length === 0 && tagProposals.length === 0)} type="submit">{submitting ? 'Submitting…' : 'Send for approval'}</button>
                    </form>
                )}
            </div>
        </section>
    )
}
