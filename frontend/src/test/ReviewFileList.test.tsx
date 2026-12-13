import {fireEvent, render, screen, waitFor} from '@testing-library/react'
import {afterEach, expect, it, vi} from 'vitest'

import {apiClient} from '../lib/apiClient'
import {ReviewFileList} from '../features/zitouna/ReviewFileList'

const viewer = vi.hoisted(() => ({file: null as unknown}))
vi.mock('react-pdf', () => ({
    pdfjs: {GlobalWorkerOptions: {}},
    Document: (props: {file: unknown}) => { viewer.file = props.file; return <div data-testid="pdf-document" /> },
    Page: () => null,
}))

afterEach(() => vi.restoreAllMocks())

const pdf = {filename: 'notes.pdf', contentUrl: '/api/admin/previews/material-files/4', mimeType: 'application/pdf', sizeBytes: 2048}
const audio = {filename: 'talk.mp3', contentUrl: '/api/admin/previews/material-files/5', mimeType: 'audio/mpeg', sizeBytes: 2048}

it('offers View only for PDFs and opens them in the viewer without downloading', async () => {
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue({data: new Blob(['%PDF-'])})
    Object.assign(URL, {createObjectURL: vi.fn(() => 'blob:review'), revokeObjectURL: vi.fn()})
    render(<ReviewFileList files={[pdf, audio]} />)

    expect(screen.getAllByRole('button', {name: 'View'})).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', {name: 'View'}))

    await screen.findByTestId('pdf-document')
    expect(get).toHaveBeenCalledWith('/api/admin/previews/material-files/4', {responseType: 'blob'})
    expect(viewer.file).toBe('blob:review')

    fireEvent.click(screen.getByRole('button', {name: 'Close'}))
    await waitFor(() => expect(screen.queryByTestId('pdf-document')).not.toBeInTheDocument())
})

it('loads rendered review pages individually and releases their URLs', async () => {
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue({
        data: new Blob(['image'], {type: 'image/jpeg'}), headers: {'x-page-count': '2'},
    })
    Object.assign(URL, {createObjectURL: vi.fn(() => 'blob:page'), revokeObjectURL: vi.fn()})
    render(<ReviewFileList files={[{...pdf, rendered: true}]} />)
    fireEvent.click(screen.getByRole('button', {name: 'Page images'}))
    await screen.findByText('Page 1 of 2')
    fireEvent.click(screen.getByRole('button', {name: 'Next'}))
    await screen.findByAltText('notes.pdf, page 2')
    expect(get.mock.calls.map(call => call[0])).toEqual([pdf.contentUrl + '/pages/1', pdf.contentUrl + '/pages/2'])
    expect(screen.getByRole('button', {name: 'Next'})).toBeDisabled()
    fireEvent.click(screen.getByRole('button', {name: 'Close'}))
    expect(URL.revokeObjectURL).toHaveBeenCalledTimes(2)
})
