import {useEffect, useState} from 'react'
import {useAuth} from '../../../auth/AuthContext'
import {getApiErrorMessage} from '../../../lib/apiClient'
import {useFileAccess} from '../../../lib/useFileAccess'
import {formatShortDate} from '../../../lib/formatDate'
import DocumentViewer from '../../../components/viewer/DocumentViewer'
import {getLearningMaterial} from '../api'
import type {LearningMaterial} from '../types'

/** Material page at #zitouna/materials/:id: the PDF with the full labeled details beside it. */
export default function MaterialViewer({id, onBack}: {id: number, onBack: () => void}) {
    const [material, setMaterial] = useState<LearningMaterial | null>(null)
    const [error, setError] = useState<string | null>(null)
    const {isReady, isAuthenticated} = useAuth()

    useEffect(() => {
        // Unapproved materials are only visible with a token, so wait until sign-in has been restored.
        if (!isReady) return
        let cancelled = false
        setMaterial(null)
        setError(null)
        getLearningMaterial(id)
            .then((result) => { if (!cancelled) setMaterial(result) })
            .catch((reason) => { if (!cancelled) setError(getApiErrorMessage(reason, 'This material could not be found.')) })
        return () => { cancelled = true }
    }, [id, isReady, isAuthenticated])

    const isPdf = material?.type === 'PDF'

    // Signed, short-lived links; the API only issues them to signed-in users who may see this material.
    const {access, error: accessError} = useFileAccess(material && isPdf ? `/api/learning-materials/${material.id}/file-access` : null)

    if (error) return <section className="section-shell mt-8"><p className="empty-state">{error}</p></section>
    if (!material) return <section className="section-shell mt-8"><p className="empty-state">Loading material…</p></section>

    const fields = ([
        ['Grade', material.gradeNote],
        ['Solution approach', material.solutionApproach],
        ['Method used', material.methodUsed],
        ['Roadmap followed', material.roadmapFollowed],
    ] as const).filter(([, value]) => value?.trim())

    const side = (
        <>
            <p className="eyebrow">{material.type}</p>
            {material.description ? <p className="doc-viewer__description">{material.description}</p> : null}
            <dl className="material-meta">
                {material.authorUsername ? <div><dt>Author</dt><dd>{material.authorUsername}</dd></div> : null}
                {material.createdAt ? <div><dt>Added</dt><dd>{formatShortDate(material.createdAt)}</dd></div> : null}
                {fields.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
            </dl>
            {material.tags.length > 0 ? (
                <div className="tag-row">{material.tags.map((tag) => <span key={tag.id}>#{tag.name}</span>)}</div>
            ) : null}
        </>
    )

    return (
        <section className="section-shell mt-8">
            <DocumentViewer
                fileUrl={isPdf ? access?.url ?? null : null}
                downloadUrl={access?.downloadUrl ?? null}
                title={material.title}
                downloadName={material.originalFilename || `${material.title}.pdf`}
                side={side}
                onBack={onBack}
                notice={!isPdf ? 'Preview is available for PDF files only.'
                    : accessError ?? 'Loading your file…'}
            />
        </section>
    )
}
