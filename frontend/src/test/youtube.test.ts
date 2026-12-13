import {describe, expect, it} from 'vitest'

import {extractYouTubeIds} from '../lib/youtube'

const ID = 'dQw4w9WgXcQ'

describe('extractYouTubeIds', () => {
    it.each([
        `https://www.youtube.com/watch?v=${ID}`,
        `http://youtube.com/watch?t=10&v=${ID}`,
        `https://m.youtube.com/shorts/${ID}`,
        `https://www.youtube.com/embed/${ID}`,
        `https://youtu.be/${ID}?si=abc`,
        `See https://youtu.be/${ID}.`,
        `[a video](https://youtu.be/${ID})`,
        `**https://youtu.be/${ID}**`,
    ])('finds the video in %s', (text) => {
        expect(extractYouTubeIds(text)).toEqual([ID])
    })

    it.each([
        `https://www.youtube.com.evil.com/watch?v=${ID}`,
        `https://evilyoutube.com/watch?v=${ID}`,
        `https://youtube.com@evil.com/watch?v=${ID}`,
        `https://music.youtube.com/watch?v=${ID}`,
        `https://www.youtu.be/${ID}`,
        `https://youtube.com:8080/watch?v=${ID}`,
        `https://evil.com/?u=https://youtu.be/${ID}`,
        `javascript://youtu.be/${ID}`,
        `javascript:https://youtu.be/${ID}`,
        `ftp://youtu.be/${ID}`,
        `youtu.be/${ID}`,
        `https://youtu.be/${ID}/extra`,
        `https://www.youtube.com/embed/${ID}/extra`,
        `https://www.youtube.com/watch/extra?v=${ID}`,
        `https://www.youtube.com/v/${ID}`,
        'https://youtu.be/tooShort',
        `https://youtu.be/${ID}x`,
        'https://www.youtube.com/watch?v=abc%2F..%2Fdef',
        'https://www.youtube.com/watch',
    ])('ignores %s', (text) => {
        expect(extractYouTubeIds(text)).toEqual([])
    })

    it('returns each video once, in order', () => {
        const text = `https://youtu.be/bbbbbbbbbbb\nhttps://youtu.be/${ID} https://youtube.com/watch?v=bbbbbbbbbbb`
        expect(extractYouTubeIds(text)).toEqual(['bbbbbbbbbbb', ID])
    })
})
