import { memo, useMemo, type CSSProperties } from 'react'
import { useInternalNode, useStore, type EdgeProps } from '@xyflow/react'

import { OLIVE_GATE_KNOT, OLIVE_MERGE_KNOT, OLIVE_TRUNK_ID, type OliveFlowEdge } from './oliveGraph'
import { branchCurve, leafCluster, olivePair, sideSprig, taperedOutline, trunkWidth, twigCurve, type Obstacle } from './oliveBranchPath'

/** Every card's box, so leaves and olives can stay off them. Rebuilt only when the nodes change. */
function useObstacles(): Obstacle[] {
  const lookup = useStore((state) => state.nodeLookup)
  return useMemo(
    () =>
      [...lookup.values()]
        .filter((node) => node.id !== OLIVE_TRUNK_ID && node.measured.width && node.measured.height)
        .map((node) => ({
          x: node.internals.positionAbsolute.x,
          y: node.internals.positionAbsolute.y,
          width: node.measured.width as number,
          height: node.measured.height as number,
        })),
    [lookup],
  )
}

/** How far apart twigs leave the same side of a card, at most. */
const TWIG_SPREAD = 12

/**
 * A stretch of trunk up to the next step, a twig out to a side item, a short twig down a side
 * column, or a faint link for any other connection. Decorative: the cards carry the meaning.
 */
function OliveBranchEdgeComponent({ id, source, target, data }: EdgeProps<OliveFlowEdge>) {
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
  const toRight = kind === 'link' ? t.x + tw / 2 > s.x + sw / 2 : data.side !== 'left'

  let curve
  let outline
  // Bark on the trunk, greener the further out a twig grows.
  let depth = 0
  if (kind === 'trunk') {
    curve = branchCurve(
      { x: s.x + sw / 2, y: data.fromGate ? s.y - OLIVE_GATE_KNOT : s.y },
      { x: t.x + tw / 2, y: data.intoMerge ? t.y + th + OLIVE_MERGE_KNOT : t.y + th },
    )
    const scale = data.strand ? 0.8 : 1
    outline = taperedOutline(curve, trunkWidth(data.sourceRank) * scale, trunkWidth(data.targetRank) * scale)
  } else if (kind === 'subtwig') {
    // Down the side column, near its inner edge (the trunk side).
    const x = toRight ? s.x + 16 : s.x + sw - 16
    curve = branchCurve({ x, y: s.y + sh }, { x: toRight ? t.x + 16 : t.x + tw - 16, y: t.y })
    outline = taperedOutline(curve, 2, 1.5)
    depth = 1
  } else if (kind === 'twig') {
    const spread = data.twigCount > 1 ? Math.min(TWIG_SPREAD, (sh - 16) / (data.twigCount - 1)) : 0
    curve = twigCurve(
      { x: toRight ? s.x + sw : s.x, y: s.y + sh / 2 + (data.twigIndex - (data.twigCount - 1) / 2) * spread },
      { x: toRight ? t.x : t.x + tw, y: t.y + th / 2 },
    )
    outline = taperedOutline(curve, 3.5, 1.5)
    depth = 0.35
  } else {
    curve = twigCurve({ x: toRight ? s.x + sw : s.x, y: s.y + sh / 2 }, { x: toRight ? t.x : t.x + tw, y: t.y + th / 2 })
    outline = taperedOutline(curve, 1.5, 1.5)
    depth = 1
  }

  const leaves =
    // Every other twig on a side carries a few leaves, mid-way where the cards don't hide them.
    kind === 'twig' && data.twigIndex % 2 === 0 ? leafCluster(curve, id, obstacles, 0.5) : kind === 'trunk' && data.sprig ? sideSprig(curve, data.sprig, id, obstacles) : ''
  const fruit = kind === 'twig' && data.optional ? olivePair(curve, 0.8, obstacles) : null

  const classes = [
    'olive-branch',
    kind === 'twig' && data.optional ? 'olive-branch--optional' : '',
    kind === 'link' ? 'olive-branch--link' : '',
  ].filter(Boolean).join(' ')

  return (
    <g className={classes} style={{ '--depth': depth } as CSSProperties} aria-hidden="true">
      <path className="olive-branch__wood" d={outline} />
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
