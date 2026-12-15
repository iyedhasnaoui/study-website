import { memo, useId } from 'react'
import type { Node, NodeProps } from '@xyflow/react'

import { SHOOT_VARIANTS, type OliveDecor, type Shoot } from './oliveDecor'

export type OliveCrownNode = Node<{ decor: OliveDecor }, 'oliveCrown'>

/** Twigs, paired-leaf shoots and olives behind the cards. Purely decorative; the cards carry the meaning. */
function OliveCrownComponent({ data }: NodeProps<OliveCrownNode>) {
  const { decor } = data
  const prefix = useId()
  const { bounds, origin } = decor
  const place = (shoot: Shoot, index: number) => (
    <use
      key={index}
      href={`#${prefix}-${shoot.variant}`}
      transform={`translate(${shoot.x} ${shoot.y}) rotate(${shoot.rotate}) scale(${shoot.scale} ${shoot.scale * shoot.flip})`}
    />
  )

  return (
    <div className="olive-crown" aria-hidden="true">
      {/* The node itself is a 1px point inside the tree, so the foliage never widens fit-to-view. */}
      <svg
        width={bounds.width}
        height={bounds.height}
        viewBox={`${bounds.x} ${bounds.y} ${bounds.width} ${bounds.height}`}
        style={{ left: bounds.x - origin.x, top: bounds.y - origin.y }}
        focusable="false"
      >
        <defs>
          {SHOOT_VARIANTS.map((variant, index) => (
            <g key={index} id={`${prefix}-${index}`}>
              <path className="olive-crown__shoot-stem" d={variant.stem} />
              <path className="olive-crown__under" d={variant.under} />
              <path className="olive-crown__leaf" d={variant.top} />
            </g>
          ))}
        </defs>
        <path className="olive-crown__blobs" d={decor.blobs} />
        <g className="olive-crown__back">{decor.shoots.map((shoot, index) => (shoot.back ? place(shoot, index) : null))}</g>
        {decor.twigs.map((twig, index) => (
          <path key={index} className="olive-crown__twig" d={twig.d} strokeWidth={twig.width} />
        ))}
        <g>{decor.shoots.map((shoot, index) => (shoot.back ? null : place(shoot, index)))}</g>
        {decor.stems ? <path className="olive-crown__stem" d={decor.stems} /> : null}
        {decor.olives.map((olive, index) => (
          <ellipse key={index} className="olive-crown__fruit" cx={olive.x} cy={olive.y} rx="3.5" ry="5" transform={`rotate(${olive.angle} ${olive.x} ${olive.y})`} />
        ))}
      </svg>
    </div>
  )
}

export const OliveCrown = memo(OliveCrownComponent)
