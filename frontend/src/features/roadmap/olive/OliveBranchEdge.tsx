import { memo, useMemo, type CSSProperties } from 'react'
import { useInternalNode, useStore, type EdgeProps } from '@xyflow/react'

import { isOliveDecorId, type OliveFlowEdge } from './oliveGraph'
import { leafCluster, olivePair, sideSprig, taperedOutline, woodCurve, type Obstacle } from './oliveBranchPath'

/** Every card's box, so leaves and olives can stay off them. Rebuilt only when the nodes change. */
function useObstacles(): Obstacle[] {
  const lookup = useStore((state) => state.nodeLookup)
  return useMemo(
    () =>
      [...lookup.values()]
        .filter((node) => !isOliveDecorId(node.id) && node.measured.width && node.measured.height)
        .map((node) => ({
          x: node.internals.positionAbsolute.x,
          y: node.internals.positionAbsolute.y,
          width: node.measured.width as number,
          height: node.measured.height as number,
        })),
    [lookup],
  )
}

/**
 * A stretch of trunk up to the next step, a twig out to a side item, a short twig down a side
 * column, or a faint link for any other connection. Decorative: the cards carry the meaning.
 */
function OliveBranchEdgeComponent({ id, source, target, data, selected, selectable }: EdgeProps<OliveFlowEdge>) {
  const sourceNode = useInternalNode(source)
  const targetNode = useInternalNode(target)
  const obstacles = useObstacles()
  const sw = sourceNode?.measured.width
  const sh = sourceNode?.measured.height
  const tw = targetNode?.measured.width
  const th = targetNode?.measured.height
  if (!sourceNode || !targetNode || !data || !sw || !sh || !tw || !th) return null

  const s = sourceNode.internals.positionAbsolute
  const t = targetNode.internals.positionAbsolute
  const { kind } = data
  // Bark on the trunk, greener the further out a twig grows.
  const { curve, startWidth, endWidth, depth } = woodCurve(data, { ...s, width: sw, height: sh }, { ...t, width: tw, height: th })
  const outline = taperedOutline(curve, startWidth, endWidth)

  const leaves =
    // Every other twig on a side carries a few leaves, mid-way where the cards don't hide them.
    kind === 'twig' && data.twigIndex % 2 === 0 ? leafCluster(curve, id, obstacles, 0.5) : kind === 'trunk' && data.sprig ? sideSprig(curve, data.sprig, id, obstacles) : ''
  const fruit = kind === 'twig' && data.optional ? olivePair(curve, 0.8, obstacles) : null

  const classes = [
    'olive-branch',
    kind === 'twig' && data.optional ? 'olive-branch--optional' : '',
    kind === 'link' ? 'olive-branch--link' : '',
    selected ? 'is-selected' : '',
  ].filter(Boolean).join(' ')
  const [p0, p1, p2, p3] = curve

  return (
    <g className={classes} style={{ '--depth': depth } as CSSProperties} aria-hidden="true">
      <path className="olive-branch__wood" d={outline} />
      {/* In the editor: a wide invisible line along the branch, so even a thin twig is easy to click. */}
      {selectable ? (
        <path className="olive-branch__hit" d={`M${p0.x} ${p0.y}C${p1.x} ${p1.y} ${p2.x} ${p2.y} ${p3.x} ${p3.y}`} />
      ) : null}
      {leaves ? <path className="olive-leaf" d={leaves} /> : null}
      {fruit && fruit.olives.length > 0 ? (
        <>
          <path className="olive-stem" d={fruit.stems} />
          {fruit.olives.map((olive, index) => (
            <ellipse key={index} className="olive-drupe" cx={olive.x} cy={olive.y} rx="3" ry="4.5" transform={`rotate(${olive.angle} ${olive.x} ${olive.y})`} />
          ))}
        </>
      ) : null}
    </g>
  )
}

export const OliveBranchEdge = memo(OliveBranchEdgeComponent)
