import {fireEvent, render, screen} from '@testing-library/react'
import {afterEach, expect, it, vi} from 'vitest'

import {MaterialCard} from '../features/zitouna/components/MaterialCard'
import {canEditMaterial} from '../features/zitouna/materialPermissions'
import type {LearningMaterial} from '../features/zitouna/types'

const material: LearningMaterial = {
    id: 7, title: 'Notes', description: null, type: 'PDF', originalFilename: 'notes.pdf', contentType: 'application/pdf',
    sizeBytes: 10, gradeNote: null, solutionApproach: null, methodUsed: null, roadmapFollowed: null, authorId: 1,
    authorUsername: 'author', moderationStatus: 'APPROVED', moderationNote: null, tags: [],
    thumbnailUrl: null, createdAt: null, updatedAt: null,
}

afterEach(() => { window.location.hash = '' })

const openMenu = () => fireEvent.click(screen.getByRole('button', {name: 'Actions for Notes'}))

it('gives the author an Edit action that opens the edit form', () => {
    render(<MaterialCard material={material} isAdmin={false} canEdit onDelete={vi.fn()}/>)
    openMenu()
    expect(screen.queryByRole('menuitem', {name: 'Delete'})).toBeNull()
    fireEvent.click(screen.getByRole('menuitem', {name: 'Edit'}))
    expect(window.location.hash).toBe('#zitouna/materials/7/edit')
})

it('gives admins Delete, and both actions when they wrote the material', () => {
    const onDelete = vi.fn()
    const view = render(<MaterialCard material={material} isAdmin onDelete={onDelete}/>)
    openMenu()
    expect(screen.queryByRole('menuitem', {name: 'Edit'})).toBeNull()
    fireEvent.click(screen.getByRole('menuitem', {name: 'Delete'}))
    expect(onDelete).toHaveBeenCalledWith(7)

    view.rerender(<MaterialCard material={material} isAdmin canEdit onDelete={onDelete}/>)
    openMenu()
    expect(screen.getByRole('menuitem', {name: 'Edit'})).toBeInTheDocument()
    expect(screen.getByRole('menuitem', {name: 'Delete'})).toBeInTheDocument()
})

it('shows no menu to other readers', () => {
    render(<MaterialCard material={material} isAdmin={false} onDelete={vi.fn()}/>)
    expect(screen.queryByRole('button', {name: 'Actions for Notes'})).toBeNull()
})

it('lets only a contributing author edit, and not a rejected material', () => {
    expect(canEditMaterial(material, true, 1)).toBe(true)
    expect(canEditMaterial(material, true, 2)).toBe(false)
    expect(canEditMaterial(material, false, 1)).toBe(false)
    expect(canEditMaterial(material, true, null)).toBe(false)
    expect(canEditMaterial({...material, moderationStatus: 'REJECTED'}, true, 1)).toBe(false)
})
