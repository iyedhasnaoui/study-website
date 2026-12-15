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
      {/* Three strands that part near the base, so the trunk is wide at the ground and gnarled. */}
      <path
        className="olive-trunk__wood"
        d={`M${MID - 22} 0 C${MID - 27} 28 ${MID - 17} 58 ${MID - 28} 88 C${MID - 34} 104 ${MID - 56} 112 ${MID - 80} ${GROUND}
            L${MID + 80} ${GROUND} C${MID + 58} 112 ${MID + 42} 104 ${MID + 34} 88 C${MID + 20} 60 ${MID + 29} 28 ${MID + 22} 0 Z`}
      />
      <path
        className="olive-trunk__strand"
        d={`M${MID - 24} 66 C${MID - 32} 86 ${MID - 52} 104 ${MID - 90} ${GROUND} L${MID - 36} ${GROUND} C${MID - 30} 104 ${MID - 22} 88 ${MID - 14} 70 Z`}
      />
      <path
        className="olive-trunk__strand"
        d={`M${MID + 22} 62 C${MID + 32} 84 ${MID + 54} 104 ${MID + 90} ${GROUND} L${MID + 40} ${GROUND} C${MID + 32} 104 ${MID + 22} 88 ${MID + 12} 68 Z`}
      />
      {/* Splits between the strands, and grain lines, so it reads as old wood rather than a blob. */}
      <path className="olive-trunk__split" d={`M${MID - 12} 62 C${MID - 14} 86 ${MID - 22} 104 ${MID - 30} ${GROUND}`} />
      <path className="olive-trunk__split" d={`M${MID + 10} 58 C${MID + 14} 84 ${MID + 22} 104 ${MID + 32} ${GROUND}`} />
      <path className="olive-trunk__grain" d={`M${MID - 9} 6 C${MID - 14} 22 ${MID - 3} 38 ${MID - 9} 58`} />
      <path className="olive-trunk__grain" d={`M${MID + 6} 14 C${MID + 12} 30 ${MID + 1} 46 ${MID + 8} 62`} />
      <path className="olive-trunk__grain" d={`M${MID - 2} 30 C${MID - 5} 46 ${MID + 3} 60 ${MID - 1} 76`} />
    </svg>
  )
}

export const OliveTrunk = memo(OliveTrunkComponent)
