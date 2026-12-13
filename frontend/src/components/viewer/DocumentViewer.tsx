import {useCallback, useEffect, useMemo, useRef, useState, type ReactNode} from 'react'
import {Document, Page, pdfjs} from 'react-pdf'
import 'react-pdf/dist/Page/TextLayer.css'

// Worker is bundled with the app (no CDN).
pdfjs.GlobalWorkerOptions.workerSrc = new URL('pdfjs-dist/build/pdf.worker.min.mjs', import.meta.url).toString()

// Hardening: XFA forms off. pdfjs-dist 6 has no eval code path (the old `isEvalSupported` option is gone),
// scripting only runs through a scripting manager that is never created here, and the annotation layer is not rendered.
const PDF_OPTIONS = {enableXfa: false}

const ZOOM_MIN = 0.5
const ZOOM_MAX = 3
const ZOOM_STEP = 0.25
const STAGE_PADDING = 16
const DEFAULT_PAGE_RATIO = Math.SQRT2 // height / width until a page reports its real size

interface DocumentViewerProps {
    /** URL of the PDF (http(s) or blob:), or null when the file cannot be shown. */
    fileUrl: string | null
    title: string
    /** Details shown under the title, above a full-width document. */
    header?: ReactNode
    /** Left out: no back button here (the page renders its own BackLink). */
    onBack?: () => void
    backLabel?: string
    /** File name offered by the Download button. */
    downloadName?: string
    /** Signed link that saves the file. null: no Download button. Left out: the displayed file itself is saved. */
    downloadUrl?: string | null
    /** Shown instead of the PDF when fileUrl is null. */
    notice?: string
}

/** Reusable PDF viewer with an optional header. Lazy-load it: it pulls in pdf.js. */
export default function DocumentViewer({fileUrl, title, header, onBack, backLabel = '← Back', downloadName, downloadUrl, notice}: DocumentViewerProps) {
    const [pageCount, setPageCount] = useState(0)
    const [pageNumber, setPageNumber] = useState(1)
    const [failed, setFailed] = useState(false)
    const [baseWidth, setBaseWidth] = useState(640)
    const [zoom, setZoom] = useState(1)
    const [downloadError, setDownloadError] = useState<string | null>(null)
    const [ratios, setRatios] = useState<Record<number, number>>({})
    const [visible, setVisible] = useState<ReadonlySet<number>>(new Set([1]))
    const stageRef = useRef<HTMLDivElement>(null)
    const wrappers = useRef<(HTMLDivElement | null)[]>([])
    const options = useMemo(() => PDF_OPTIONS, [])
    const showingDocument = Boolean(fileUrl) && !failed
    const canDownload = showingDocument && downloadUrl !== null
    const pageWidth = Math.round(baseWidth * zoom)

    useEffect(() => {
        const stage = stageRef.current
        if (!stage || typeof ResizeObserver === 'undefined') return
        const measure = () => setBaseWidth(Math.max(240, Math.floor(stage.clientWidth) - STAGE_PADDING * 2))
        measure()
        const observer = new ResizeObserver(measure)
        observer.observe(stage)
        return () => observer.disconnect()
    }, [fileUrl])

    // Pages render lazily: only those within ~800px of the viewport are drawn; the rest are empty boxes of the right size.
    useEffect(() => {
        const stage = stageRef.current
        if (!stage || pageCount === 0) return
        if (typeof IntersectionObserver === 'undefined') {
            setVisible(new Set(Array.from({length: pageCount}, (_, index) => index + 1)))
            return
        }
        const observer = new IntersectionObserver((entries) => {
            setVisible((previous) => {
                const next = new Set(previous)
                for (const entry of entries) {
                    const number = Number((entry.target as HTMLElement).dataset.page)
                    if (entry.isIntersecting) next.add(number)
                    else next.delete(number)
                }
                return next
            })
        }, {root: stage, rootMargin: '800px 0px'})
        wrappers.current.slice(0, pageCount).forEach((element) => element && observer.observe(element))
        return () => observer.disconnect()
    }, [pageCount])

    const scrollToPage = useCallback((target: number) => {
        const wrapper = wrappers.current[target - 1]
        stageRef.current?.scrollTo?.({top: Math.max(0, (wrapper?.offsetTop ?? 0) - STAGE_PADDING)})
    }, [])

    // Keep the page counter in step with scrolling.
    const frame = useRef(0)
    const onScroll = () => {
        if (frame.current) return
        frame.current = requestAnimationFrame(() => {
            frame.current = 0
            const stage = stageRef.current
            if (!stage || pageCount === 0) return
            if (stage.scrollTop + stage.clientHeight >= stage.scrollHeight - 2) { setPageNumber(pageCount); return }
            const probe = stage.scrollTop + stage.clientHeight / 3
            let current = 1
            for (let number = 1; number <= pageCount; number += 1) {
                if ((wrappers.current[number - 1]?.offsetTop ?? Infinity) <= probe) current = number
                else break
            }
            setPageNumber(current)
        })
    }
    useEffect(() => () => cancelAnimationFrame(frame.current), [])

    // Without a signed download link (admin review files, shown from a blob URL) the file is fetched and saved as a blob.
    const download = async () => {
        if (!fileUrl) return
        setDownloadError(null)
        try {
            if (downloadUrl) {
                // Signed link on the file host: it answers with Content-Disposition: attachment, so the browser just saves it.
                const link = document.createElement('a')
                link.href = downloadUrl
                link.download = downloadName || 'document.pdf'
                document.body.appendChild(link)
                link.click()
                link.remove()
                return
            }
            const response = await fetch(fileUrl)
            if (!response.ok) throw new Error(`HTTP ${response.status}`)
            const objectUrl = URL.createObjectURL(await response.blob())
            const link = document.createElement('a')
            link.href = objectUrl
            link.download = downloadName || 'document.pdf'
            document.body.appendChild(link)
            link.click()
            link.remove()
            window.setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000)
        } catch (reason) {
            console.error('PDF viewer: download failed', reason)
            setDownloadError('Unable to download this file.')
        }
    }

    const changeZoom = (delta: number) => {
        const stage = stageRef.current
        const position = stage && stage.scrollHeight > 0 ? stage.scrollTop / stage.scrollHeight : 0
        setZoom((current) => Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, Math.round((current + delta) * 100) / 100)))
        // Keep roughly the same place in the document once the pages have been resized.
        requestAnimationFrame(() => { if (stage) stage.scrollTop = position * stage.scrollHeight })
    }

    const heading = <h2 className="doc-viewer__title">{title}</h2>
    const details = header ? <div className="doc-viewer__header">{header}</div> : null
    const downloadButton = canDownload ? (
        <button type="button" className="doc-viewer__btn" onClick={() => void download()}>Download</button>
    ) : null

    return (
        <div className="doc-viewer">
            <div className="doc-viewer__bar">
                {onBack ? (
                    <div className="doc-viewer__actions">
                        <button type="button" className="doc-viewer__btn" onClick={onBack}>{backLabel}</button>
                        {downloadButton}
                    </div>
                ) : null}
                {onBack ? (
                    <>
                        {heading}
                        {details}
                    </>
                ) : (
                    // No actions row: Download sits at the right of the last line of details, or of the title without them.
                    <>
                        {details ? heading : null}
                        <div className="doc-viewer__row">
                            {details ?? heading}
                            {downloadButton}
                        </div>
                    </>
                )}
                {downloadError ? <p className="form-error" role="alert">{downloadError}</p> : null}
            </div>
            <div className="doc-viewer__main">
                <div ref={stageRef} onScroll={onScroll} tabIndex={showingDocument ? 0 : undefined}
                     aria-label={showingDocument ? 'Document pages' : undefined}
                     className={`doc-viewer__stage${showingDocument ? ' doc-viewer__stage--document' : ''}`}>
                    {showingDocument ? (
                        <Document
                            file={fileUrl}
                            // Not suspense: react-pdf's default suspends inside the page-level Suspense boundary, which
                            // discards and remounts the viewer on every load (an endless refetch loop). Errors show below.
                            suspense={false}
                            options={options}
                            loading={<p className="empty-state">Loading document…</p>}
                            error={<p className="empty-state">Unable to load this document.</p>}
                            onLoadSuccess={({numPages}) => { setPageCount(numPages); setPageNumber(1) }}
                            onLoadError={(reason) => { console.error('PDF viewer: failed to load document', reason); setFailed(true) }}
                        >
                            <div className="doc-viewer__pages">
                                {Array.from({length: pageCount}, (_, index) => index + 1).map((number) => (
                                    <div key={number} data-page={number} className="doc-viewer__page"
                                         ref={(element) => { wrappers.current[number - 1] = element }}
                                         style={{width: pageWidth, height: Math.round(pageWidth * (ratios[number] ?? ratios[1] ?? DEFAULT_PAGE_RATIO))}}>
                                        {visible.has(number) ? (
                                            <Page suspense={false} pageNumber={number} width={pageWidth} renderAnnotationLayer={false}
                                                  renderTextLayer renderForms={false}
                                                  devicePixelRatio={Math.max(window.devicePixelRatio || 1, Math.min(2, 2600 / pageWidth))}
                                                  onLoadSuccess={(page) => {
                                                      const ratio = page.originalHeight / page.originalWidth
                                                      setRatios((previous) => previous[number] === ratio ? previous : {...previous, [number]: ratio})
                                                  }} />
                                        ) : null}
                                    </div>
                                ))}
                            </div>
                        </Document>
                    ) : (
                        <p className="empty-state">{failed ? 'Unable to load this document.' : notice ?? 'This file is not available.'}</p>
                    )}
                </div>
                {showingDocument && pageCount > 0 ? (
                    <div className="doc-viewer__pager">
                        <button type="button" className="doc-viewer__btn" disabled={pageNumber <= 1}
                                onClick={() => scrollToPage(pageNumber - 1)}>Previous</button>
                        <span aria-live="polite">Page {pageNumber} of {pageCount}</span>
                        <button type="button" className="doc-viewer__btn" disabled={pageNumber >= pageCount}
                                onClick={() => scrollToPage(pageNumber + 1)}>Next</button>
                        <span className="doc-viewer__zoom">
                            <button type="button" className="doc-viewer__btn" aria-label="Zoom out" disabled={zoom <= ZOOM_MIN}
                                    onClick={() => changeZoom(-ZOOM_STEP)}>−</button>
                            <span aria-live="polite">{Math.round(zoom * 100)}%</span>
                            <button type="button" className="doc-viewer__btn" aria-label="Zoom in" disabled={zoom >= ZOOM_MAX}
                                    onClick={() => changeZoom(ZOOM_STEP)}>+</button>
                        </span>
                    </div>
                ) : null}
            </div>
        </div>
    )
}
