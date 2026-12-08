import {fireEvent, render, screen} from '@testing-library/react'
import {expect, it} from 'vitest'

import {YouTubeEmbeds} from '../components/YouTubeEmbeds'
import {ClampedText} from '../features/zitouna/components/ClampedText'

const text = 'Watch https://youtu.be/dQw4w9WgXcQ'

it('loads the player only after a click', () => {
    const {container} = render(<YouTubeEmbeds text={text} />)
    expect(container.querySelector('iframe, img')).toBeNull()

    fireEvent.click(screen.getByRole('button', {name: 'Play YouTube video'}))

    const frame = screen.getByTitle('YouTube video')
    expect(frame).toHaveAttribute('src', 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ')
    expect(frame).toHaveAttribute('sandbox', 'allow-scripts allow-same-origin allow-presentation')
    expect(frame).toHaveAttribute('referrerpolicy', 'strict-origin-when-cross-origin')
    expect(frame).toHaveFocus()
})

it('shows the videos of a clamped text only when expanded, even if the text fits', () => {
    render(<ClampedText text={text} lines={1} extra={<YouTubeEmbeds text={text} />} />)
    expect(screen.queryByRole('button', {name: 'Play YouTube video'})).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', {name: 'Show more'}))

    expect(screen.getByRole('button', {name: 'Play YouTube video'})).toBeVisible()
})
