import { memo, useId } from 'react'

import { OLIVE_TRUNK_WIDTH } from './oliveGraph'

const HEIGHT = 136
const MID = OLIVE_TRUNK_WIDTH / 2
const GROUND = 122

/** The trunk under the main topic and a faint ground line. Purely decorative. */
function OliveTrunkComponent() {
  const fade = useId()

  return (
    <svg width={OLIVE_TRUNK_WIDTH} height={HEIGHT} viewBox={`0 0 ${OLIVE_TRUNK_WIDTH} ${HEIGHT}`} className="olive-trunk block" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id={fade} x1="0" x2="1" y1="0" y2="0">
          <stop offset="0" stopColor="currentColor" stopOpacity="0" />
          <stop offset=".5" stopColor="currentColor" stopOpacity=".45" />
          <stop offset="1" stopColor="currentColor" stopOpacity="0" />
        </linearGradient>
      </defs>
      <ellipse cx={MID} cy={GROUND + 2} rx="150" ry="7" className="olive-trunk__shade" />
      <line x1="0" x2={OLIVE_TRUNK_WIDTH} y1={GROUND} y2={GROUND} stroke={`url(#${fade})`} strokeWidth="2" className="olive-trunk__ground" />
      {/* One smooth silhouette: as thick as the spine at the top, flaring to a wider, uneven foot. */}
      <path
        className="olive-trunk__wood"
        d={`M${MID - 12} 0 C${MID - 13} 30 ${MID - 14} 44 ${MID - 17} 60 C${MID - 21} 78 ${MID - 30} 92 ${MID - 46} 104
            C${MID - 60} 112 ${MID - 84} 114 ${MID - 98} ${GROUND} L${MID + 88} ${GROUND} C${MID + 72} 114 ${MID + 54} 112 ${MID + 40} 102
            C${MID + 27} 92 ${MID + 21} 78 ${MID + 17} 60 C${MID + 14} 44 ${MID + 13} 30 ${MID + 12} 0 Z`}
      />
      {/* Bark lines running down the trunk and out along the foot, and two faint knots. */}
      <path className="olive-trunk__bark" d={`M${MID - 5} 4 C${MID - 7} 30 ${MID - 6} 60 ${MID - 12} 90 C${MID - 16} 102 ${MID - 24} 110 ${MID - 36} ${GROUND}`} />
      <path className="olive-trunk__bark" d={`M${MID + 6} 8 C${MID + 8} 34 ${MID + 7} 62 ${MID + 14} 90 C${MID + 18} 102 ${MID + 28} 110 ${MID + 42} ${GROUND}`} />
      <path className="olive-trunk__bark" d={`M${MID - 1} 44 C${MID - 2} 66 ${MID + 1} 84 ${MID - 2} 108`} />
      <path className="olive-trunk__knot" d={`M${MID - 12} 74 C${MID - 11} 67 ${MID - 5} 67 ${MID - 4} 74`} />
      <path className="olive-trunk__knot" d={`M${MID + 6} 52 C${MID + 7} 46 ${MID + 12} 46 ${MID + 13} 52`} />
    </svg>
  )
}

export const OliveTrunk = memo(OliveTrunkComponent)
