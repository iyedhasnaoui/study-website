import {fireEvent, render, screen, waitFor} from '@testing-library/react'
import {beforeEach, expect, it, vi} from 'vitest'

import {MaterialEditForm} from '../features/zitouna/components/MaterialEditForm'
import {updateLearningMaterial} from '../features/zitouna/api'
import type {LearningMaterial} from '../features/zitouna/types'

vi.mock('../features/zitouna/api', () => ({updateLearningMaterial: vi.fn()}))
// The tag and roadmap pickers fetch suggestions; the form only needs their values here.
vi.mock('../components/TagAutocomplete', async (original) => ({
    ...(await original<typeof import('../components/TagAutocomplete')>()),
    TagAutocomplete: () => null,
}))
vi.mock('../components/RoadmapAutocomplete', () => ({RoadmapAutocomplete: () => null}))

const material: LearningMaterial = {
    id: 7, title: 'Notes', description: null, type: 'PDF', originalFilename: 'notes.pdf', contentType: 'application/pdf',
    sizeBytes: 10, gradeNote: null, solutionApproach: null, methodUsed: null, roadmapFollowed: null, authorId: 1,
    authorUsername: 'author', moderationStatus: 'APPROVED', moderationNote: null,
    tags: [{id: 3, name: 'TUM', field: 'INSTITUTION'} as LearningMaterial['tags'][number]],
    thumbnailUrl: null, createdAt: null, updatedAt: null,
}

beforeEach(() => {
    vi.mocked(updateLearningMaterial).mockReset()
    vi.mocked(updateLearningMaterial).mockResolvedValue(material)
})

const fileInput = () => screen.getByLabelText('Replace file') as HTMLInputElement

it('shows the current file and sends a replacement with its own type', async () => {
    render(<MaterialEditForm material={material} onSaved={vi.fn()} onCancel={vi.fn()}/>)
    expect(screen.getByText('notes.pdf')).toBeVisible()

    const audio = new File(['ID3'], 'talk.mp3', {type: 'audio/mpeg'})
    fireEvent.change(fileInput(), {target: {files: [audio]}})
    fireEvent.click(screen.getByRole('button', {name: 'Send for approval'}))

    await waitFor(() => expect(updateLearningMaterial).toHaveBeenCalled())
    const [id, payload, file] = vi.mocked(updateLearningMaterial).mock.calls[0]
    expect(id).toBe(7)
    expect(payload.type).toBe('AUDIO')
    expect(file).toBe(audio)
})

it('keeps the current file when the member changes their mind', async () => {
    render(<MaterialEditForm material={material} onSaved={vi.fn()} onCancel={vi.fn()}/>)
    fireEvent.change(fileInput(), {target: {files: [new File(['x'], 'other.pdf', {type: 'application/pdf'})]}})
    fireEvent.click(screen.getByRole('button', {name: 'Keep current file'}))
    expect(screen.queryByRole('button', {name: 'Keep current file'})).toBeNull()

    fireEvent.click(screen.getByRole('button', {name: 'Send for approval'}))
    await waitFor(() => expect(updateLearningMaterial).toHaveBeenCalled())
    const [, payload, file] = vi.mocked(updateLearningMaterial).mock.calls[0]
    expect(payload.type).toBe('PDF')
    expect(file).toBeNull()
})

it('marks a replacement that is still awaiting approval', () => {
    render(<MaterialEditForm material={{...material, pendingRevision: true, pendingFile: true, originalFilename: 'new.pdf'}}
                             onSaved={vi.fn()} onCancel={vi.fn()}/>)
    expect(screen.getByText('new.pdf')).toBeVisible()
    expect(screen.getByText('Awaiting approval')).toBeVisible()
})
