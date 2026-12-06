import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'

import { AttachmentCount } from '../components/AttachmentCount'

it.each([[1, '1 attachment'], [3, '3 attachments']])('labels %s as "%s"', (count, label) => {
  render(<AttachmentCount count={count} />)
  expect(screen.getByRole('img', { name: label })).toHaveAttribute('title', label)
})
