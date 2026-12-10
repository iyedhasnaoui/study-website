import { fireEvent, render, screen, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'

import { TagManager } from '../features/zitouna/components/TagManager'
import type { TagTypeDefinition, ZitounaTag } from '../features/zitouna/types'

const types: TagTypeDefinition[] = [
  { id: 1, name: 'University', field: 'INSTITUTION', minimumInstitutions: 0, minimumPrograms: 0, active: true },
  { id: 2, name: 'Company', field: 'INSTITUTION', minimumInstitutions: 0, minimumPrograms: 0, active: true },
  { id: 3, name: 'Master', field: 'PROGRAM', minimumInstitutions: 1, minimumPrograms: 0, active: true },
  { id: 4, name: 'Subtopic', field: 'SUBTOPIC', minimumInstitutions: 0, minimumPrograms: 0, active: true },
]

const tag = (id: number, name: string, field: ZitounaTag['field'], type: string, aliases: string[] = []): ZitounaTag => ({
  id, name, field, type, parentId: field === 'SUBTOPIC' ? 99 : null, parentName: field === 'SUBTOPIC' ? 'Analysis' : null,
  status: 'APPROVED', aliases, decisionReason: null,
})

const tags = [
  tag(1, 'TUM', 'INSTITUTION', 'University', ['Technical University of Munich']),
  tag(2, 'Siemens', 'INSTITUTION', 'Company'),
  tag(3, 'Limits', 'SUBTOPIC', 'Subtopic'),
]

it('filters by name or alias, field and type', () => {
  render(<TagManager tags={tags} tagTypes={types} onCheck={vi.fn()} onSave={vi.fn()} />)
  expect(screen.getByText('3 tags')).toBeInTheDocument()

  fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'munich' } })
  expect(screen.getByText('1 tag')).toBeInTheDocument()
  expect(screen.getByRole('form', { name: 'Edit TUM' })).toBeInTheDocument()

  fireEvent.change(screen.getByRole('searchbox'), { target: { value: '' } })
  const filters = screen.getByRole('search')
  fireEvent.change(within(filters).getByLabelText('Field'), { target: { value: 'INSTITUTION' } })
  expect(screen.getByText('2 tags')).toBeInTheDocument()
  fireEvent.change(within(filters).getByLabelText('Type'), { target: { value: 'Company' } })
  expect(screen.getByText('1 tag')).toBeInTheDocument()
  expect(screen.getByRole('form', { name: 'Edit Siemens' })).toBeInTheDocument()
})

it('limits the type to the field and keeps subtopics in their field', () => {
  render(<TagManager tags={tags} tagTypes={types} onCheck={vi.fn()} onSave={vi.fn()} />)
  const row = within(screen.getByRole('form', { name: 'Edit TUM' }))
  expect(row.getByRole('button', { name: 'Save' })).toBeDisabled()

  fireEvent.change(row.getByLabelText('Field'), { target: { value: 'PROGRAM' } })
  const typeOptions = within(row.getByLabelText('Type')).getAllByRole('option').map((option) => option.textContent)
  expect(typeOptions).toEqual(['Choose a type', 'Master'])
  expect(within(row.getByLabelText('Field')).queryByText('Subtopic')).not.toBeInTheDocument()

  expect(within(screen.getByRole('form', { name: 'Edit Limits' })).getByLabelText('Field')).toBeDisabled()
})

it('asks before saving an edit that sends contributions to needs fixing', async () => {
  const onCheck = vi.fn().mockResolvedValue(2)
  const onSave = vi.fn().mockResolvedValue(2)
  render(<TagManager tags={tags} tagTypes={types} onCheck={onCheck} onSave={onSave} />)
  const row = within(screen.getByRole('form', { name: 'Edit TUM' }))

  fireEvent.change(row.getByLabelText('Field'), { target: { value: 'PROGRAM' } })
  fireEvent.change(row.getByLabelText('Type'), { target: { value: '3' } })
  fireEvent.click(row.getByRole('button', { name: 'Save' }))

  expect(await row.findByRole('alert')).toHaveTextContent('2 published contributions will no longer meet the tag rules')
  expect(onCheck).toHaveBeenCalledWith(tags[0], 'TUM', 3)
  expect(onSave).not.toHaveBeenCalled()

  fireEvent.click(row.getByRole('button', { name: 'Save anyway' }))
  expect(await row.findByText('Saved. 2 contributions now need fixing.')).toBeInTheDocument()
  expect(onSave).toHaveBeenCalledWith(tags[0], 'TUM', 3)
})

it('saves a harmless rename directly and shows the server error otherwise', async () => {
  const onCheck = vi.fn().mockResolvedValueOnce(0).mockRejectedValueOnce({
    isAxiosError: true, response: { data: { message: 'A tag named “Siemens” already exists; merge the two instead' } },
  })
  const onSave = vi.fn().mockResolvedValue(0)
  render(<TagManager tags={tags} tagTypes={types} onCheck={onCheck} onSave={onSave} />)
  const row = within(screen.getByRole('form', { name: 'Edit TUM' }))

  fireEvent.change(row.getByLabelText('Name'), { target: { value: 'TU Munich' } })
  fireEvent.click(row.getByRole('button', { name: 'Save' }))
  expect(await row.findByText('Saved.')).toBeInTheDocument()
  expect(onSave).toHaveBeenCalledWith(tags[0], 'TU Munich', 1)

  fireEvent.change(row.getByLabelText('Name'), { target: { value: 'Siemens' } })
  fireEvent.click(row.getByRole('button', { name: 'Save' }))
  expect(await row.findByRole('alert')).toBeInTheDocument()
  expect(onSave).toHaveBeenCalledTimes(1)
})
