import {useEffect, useState} from 'react'
import {useAuth} from '../../../auth/AuthContext'
import {getApiErrorMessage} from '../../../lib/apiClient'
import {useFileAccess} from '../../../lib/useFileAccess'
import {formatShortDate} from '../../../lib/formatDate'
import {BackLink} from '../../../components/BackLink'
import DocumentViewer from '../../../components/viewer/DocumentViewer'
import {getLearningMaterial} from '../api'
import type {LearningMaterial} from '../types'
import {ClampedText} from './ClampedText'
import {MaterialEditForm} from './MaterialEditForm'
import {RejectedEditNote} from '../../../components/RejectedEditNote'
import {canEditMaterial} from '../materialPermissions'

/** Material page at #zitouna/materials/:id: compact labeled details above a full-width PDF. */
export default function MaterialViewer({id, startEditing = false, backLabel, onBack}: {
    id: number
    /** Opened from a card's "Edit" (#zitouna/materials/<id>/edit): show the edit form first. */
    startEditing?: boolean
    backLabel: string
    onBack: () => void
}) {
    const [material, setMaterial] = useState<LearningMaterial | null>(null)
    const [error, setError] = useState<string | null>(null)
    const [isEditing, setIsEditing] = useState(startEditing)
    const {isReady, isAuthenticated, session, canContribute} = useAuth()

    useEffect(() => {
        // Unapproved materials are only visible with a token, so wait until sign-in has been restored.
        if (!isReady) return
        let cancelled = false
        setMaterial(null)
        setError(null)
        setIsEditing(startEditing)
        getLearningMaterial(id)
            .then((result) => { if (!cancelled) setMaterial(result) })
            .catch((reason) => { if (!cancelled) setError(getApiErrorMessage(reason, 'This material could not be found.')) })
        return () => { cancelled = true }
    }, [id, isReady, isAuthenticated, startEditing])

    // Leaving the edit form shows the material; the address follows without a new history entry.
    const stopEditing = () => {
        setIsEditing(false)
        if (startEditing) window.history.replaceState(window.history.state, '', `#zitouna/materials/${id}`)
    }

    const isPdf = material?.type === 'PDF'

    // Signed, short-lived links; the API only issues them to signed-in users who may see this material.
    // Paused while editing, so a saved edit that replaces the file fetches the link to the new one.
    const {access, error: accessError} = useFileAccess(material && isPdf ? `/api/learning-materials/${material.id}/file-access` : null, !isEditing)

    const back = <BackLink label={backLabel} onClick={onBack} />
    if (error) return <section className="section-shell mt-4">{back}<p className="empty-state">{error}</p></section>
    if (!material) return <section className="section-shell mt-4">{back}</section>

    const canEdit = canEditMaterial(material, canContribute, session?.user.id ?? null)
    // Back on the left; the owner's edit state and action on the right of the same row.
    const topRow = canEdit || material.pendingRevision || material.editRejectedAt ? (
        <div className="flex flex-wrap items-baseline justify-between gap-x-4">
            {back}
            <div className="mb-4 flex flex-wrap items-baseline gap-x-4 gap-y-1">
                {material.pendingRevision ? (
                    <span role="status" className="roadmap-muted text-xs">
                        Your changes are awaiting approval. Readers see the approved version.
                    </span>
                ) : null}
                <RejectedEditNote rejectedAt={material.editRejectedAt} note={material.editRejectionNote} />
                {canEdit && !isEditing ? (
                    <button type="button" className="roadmap-link" onClick={() => setIsEditing(true)}>Edit details</button>
                ) : null}
            </div>
        </div>
    ) : back

    if (isEditing && canEdit) {
        return (
            <section className="section-shell mt-4">
                {topRow}
                <MaterialEditForm
                    material={material}
                    onCancel={stopEditing}
                    onSaved={(updated) => { setMaterial(updated); stopEditing() }}
                />
            </section>
        )
    }

    const fields = ([
        ['Grade', material.gradeNote],
        ['Solution approach', material.solutionApproach],
        ['Method used', material.methodUsed],
        ['Roadmap followed', material.roadmapFollowed],
    ] as const).filter(([, value]) => value?.trim())

    const header = (
        <>
            {material.description ? (
                <div className="doc-viewer__description"><ClampedText key={material.id} text={material.description} lines={1} /></div>
            ) : null}
            <div className="doc-viewer__facts">
                <p className="eyebrow">{material.type}</p>
                <dl className="material-meta">
                    {material.authorUsername ? <div><dt>Author</dt><dd>{material.authorUsername}</dd></div> : null}
                    {material.createdAt ? <div><dt>Added</dt><dd>{formatShortDate(material.createdAt)}</dd></div> : null}
                    {fields.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
                </dl>
                {material.tags.length > 0 ? (
                    <div className="tag-row">{material.tags.map((tag) => <span key={tag.id}>#{tag.name}</span>)}</div>
                ) : null}
            </div>
        </>
    )

    return (
        <section className="section-shell viewer-page">
            {topRow}
            <DocumentViewer
                fileUrl={isPdf ? access?.url ?? null : null}
                downloadUrl={access?.downloadUrl ?? null}
                title={material.title}
                downloadName={material.originalFilename || `${material.title}.pdf`}
                header={header}
                notice={!isPdf ? 'Preview is available for PDF files only.'
                    : accessError ?? 'Loading your file…'}
            />
        </section>
    )
}
