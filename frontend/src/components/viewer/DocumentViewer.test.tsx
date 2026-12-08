import {fireEvent, render, screen, waitFor} from '@testing-library/react'
import {afterEach, expect, it, vi} from 'vitest'

import DocumentViewer from './DocumentViewer'

vi.mock('react-pdf', () => ({
    pdfjs: {GlobalWorkerOptions: {}},
    Document: () => <div data-testid="pdf-document" />,
    Page: () => null,
}))

afterEach(() => vi.restoreAllMocks())

it('downloads the file under the given name', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue({ok: true, blob: async () => new Blob(['%PDF-'])} as Response)
    Object.assign(URL, {createObjectURL: vi.fn(() => 'blob:saved'), revokeObjectURL: vi.fn()})
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
        expect(this.download).toBe('notes.pdf')
        expect(this.href).toBe('blob:saved')
    })
    render(<DocumentViewer fileUrl="http://files.test/a.pdf" title="Notes" downloadName="notes.pdf" onBack={vi.fn()} />)

    fireEvent.click(screen.getByRole('button', {name: 'Download'}))

    await waitFor(() => expect(click).toHaveBeenCalledTimes(1))
    expect(fetchMock).toHaveBeenCalledWith('http://files.test/a.pdf')
})

it('saves through the signed download link without fetching the file', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch')
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
        expect(this.href).toBe('http://files.test/a.pdf?d=attachment')
        expect(this.download).toBe('notes.pdf')
    })
    render(<DocumentViewer fileUrl="http://files.test/a.pdf?d=inline" downloadUrl="http://files.test/a.pdf?d=attachment"
                           title="Notes" downloadName="notes.pdf" onBack={vi.fn()} />)

    fireEvent.click(screen.getByRole('button', {name: 'Download'}))

    expect(click).toHaveBeenCalledTimes(1)
    expect(fetchMock).not.toHaveBeenCalled()
})

it('hides Download when downloads are not offered', () => {
    render(<DocumentViewer fileUrl="http://files.test/a.pdf" downloadUrl={null} title="Notes" onBack={vi.fn()} />)
    expect(screen.queryByRole('button', {name: 'Download'})).not.toBeInTheDocument()
})

it('has no Download button, and no side panel, when there is no file', () => {
    render(<DocumentViewer fileUrl={null} title="Notes" onBack={vi.fn()} notice="Not available" />)

    expect(screen.queryByRole('button', {name: 'Download'})).not.toBeInTheDocument()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    expect(screen.getByText('Not available')).toBeInTheDocument()
})

it('shows an error when the download fails', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue({ok: false, status: 500} as Response)
    vi.spyOn(console, 'error').mockImplementation(() => {})
    render(<DocumentViewer fileUrl="http://files.test/a.pdf" title="Notes" onBack={vi.fn()} />)

    fireEvent.click(screen.getByRole('button', {name: 'Download'}))

    expect(await screen.findByRole('alert')).toHaveTextContent('Unable to download this file.')
})

it('shows header details without a side panel', () => {
    render(<DocumentViewer fileUrl={null} title="Notes" header={<p>Week one</p>} onBack={vi.fn()} />)

    expect(screen.getByText('Week one')).toBeInTheDocument()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
})
