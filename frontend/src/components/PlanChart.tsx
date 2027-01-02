import { useEffect, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { chancePct } from '../time'
import type { PullPlan } from '../types'

const CHART = { left: 44, right: 18, top: 26, bottom: 30 }
/** "내 계획 1,260회 · 99.9% 이상"이 들어갈 너비 (13px 굵은 글자) */
const LABEL_ROOM = 190

/** 가로축 눈금 간격: 눈금이 6개를 넘지 않는 가장 작은 깔끔한 수 */
const tickStep = (max: number) => [10, 20, 25, 50, 100, 200, 250, 500].find((step) => max / step <= 6) ?? 1000

/** 그래프가 쓰는 것: 횟수마다의 누적 확률과, 내가 뽑을 횟수의 확률 */
export type PlanCurve = Pick<PullPlan, 'curve' | 'worstPulls' | 'pulls' | 'chance'>

/**
 * 횟수별 누적 확률 그래프 (선 하나 + 옅은 면). 내 계획(뽑을 횟수)에 점을 찍고, 가리키거나 방향키로 움직이면 그 횟수의 확률을 보여 준다.
 * 색은 게임 강조색 하나만 쓰고 글자는 글자색을 쓴다. 같은 숫자는 아래 표에도 있다
 */
export function PlanChart({ plan }: { plan: PlanCurve }) {
  const frame = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(640)
  /** 가리키는 점 (points의 번호). 없으면 내 계획만 보인다 */
  const [active, setActive] = useState<number | null>(null)

  useEffect(() => {
    const element = frame.current
    if (!element) return
    const update = () => setWidth(Math.max(260, Math.round(element.clientWidth)))
    update()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(update)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  // 계획이 바뀌면 가리키던 점은 잊는다
  useEffect(() => setActive(null), [plan])

  const height = width < 420 ? 190 : 230
  const points = useMemo(() => [{ pulls: 0, chance: 0 }, ...plan.curve], [plan])
  const max = plan.worstPulls
  const x = (pulls: number) => CHART.left + (Math.min(pulls, max) / max) * (width - CHART.left - CHART.right)
  const y = (chance: number) => height - CHART.bottom - chance * (height - CHART.top - CHART.bottom)
  const line = points.map((point, index) => `${index === 0 ? 'M' : 'L'}${x(point.pulls).toFixed(1)} ${y(point.chance).toFixed(1)}`).join(' ')
  const area = `${line} L${x(max).toFixed(1)} ${y(0).toFixed(1)} L${x(0).toFixed(1)} ${y(0).toFixed(1)} Z`
  const step = tickStep(max)
  const ticks = Array.from({ length: Math.floor(max / step) + 1 }, (_, index) => index * step)
  const mine = { pulls: Math.min(plan.pulls, max), chance: plan.chance }
  const shown = active === null ? null : points[active]

  const nearest = (clientX: number) => {
    const box = frame.current?.getBoundingClientRect()
    if (!box) return null
    const pulls = ((clientX - box.left - CHART.left) / (width - CHART.left - CHART.right)) * max
    let best = 0
    for (let index = 1; index < points.length; index++) {
      if (Math.abs(points[index].pulls - pulls) < Math.abs(points[best].pulls - pulls)) best = index
    }
    return best
  }

  const onPointer = (event: PointerEvent<HTMLDivElement>) => setActive(nearest(event.clientX))

  const onKey = (event: KeyboardEvent<HTMLDivElement>) => {
    // 처음 누르면 내 계획에 가장 가까운 점에서 시작한다
    const start = active ?? points.reduce((best, point, index) => (Math.abs(point.pulls - mine.pulls) < Math.abs(points[best].pulls - mine.pulls) ? index : best), 0)
    const move = (next: number) => {
      event.preventDefault()
      setActive(Math.max(0, Math.min(points.length - 1, next)))
    }
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') move(active === null ? start : start + 1)
    else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') move(active === null ? start : start - 1)
    else if (event.key === 'Home') move(0)
    else if (event.key === 'End') move(points.length - 1)
    else if (event.key === 'Escape') setActive(null)
  }

  const focus = shown ?? mine
  // 선은 오른쪽 위로 올라가므로 점의 왼쪽 위가 비어 있다: 글은 거기에 쓰고, 왼쪽에 자리가 없을 때만 오른쪽에 쓴다
  const labelLeft = x(mine.pulls) - CHART.left > LABEL_ROOM
  const tipLeft = shown ? x(shown.pulls) > width * 0.6 : false

  return (
    <div
      ref={frame}
      className="plan-chart"
      role="slider"
      tabIndex={0}
      aria-label="횟수별 확률 살펴보기"
      aria-orientation="horizontal"
      aria-valuemin={0}
      aria-valuemax={max}
      aria-valuenow={focus.pulls}
      aria-valuetext={`${focus.pulls}회 안에 ${chancePct(focus.chance)}`}
      onPointerMove={onPointer}
      onPointerDown={onPointer}
      onPointerLeave={() => setActive(null)}
      onKeyDown={onKey}
      onBlur={() => setActive(null)}
    >
      <svg width={width} height={height} viewBox={`0 0 ${width} ${height}`} aria-hidden="true" focusable="false">
        {[0, 0.25, 0.5, 0.75, 1].map((level) => (
          <g key={level}>
            <line className="plan-grid" x1={CHART.left} x2={width - CHART.right} y1={y(level)} y2={y(level)} />
            <text className="plan-axis" x={CHART.left - 8} y={y(level)} textAnchor="end" dominantBaseline="middle">
              {level * 100}%
            </text>
          </g>
        ))}
        {ticks.map((tick) => (
          <text
            key={tick}
            className="plan-axis"
            // 오른쪽 끝의 네 자리 숫자(1500회)는 가운데에 두면 그림 밖으로 잘린다
            x={tick === max && tick >= 1000 ? width : x(tick)}
            y={height - CHART.bottom + 18}
            textAnchor={tick === max && tick >= 1000 ? 'end' : 'middle'}
          >
            {tick === 0 ? '0' : `${tick}회`}
          </text>
        ))}
        <path className="plan-area" d={area} />
        <path className="plan-line" d={line} />
        {/* 내 계획 */}
        <line className="plan-mark" x1={x(mine.pulls)} x2={x(mine.pulls)} y1={y(mine.chance)} y2={y(0)} />
        <circle className="plan-dot" cx={x(mine.pulls)} cy={y(mine.chance)} r={5} />
        {!shown && (
          <text className="plan-label" x={x(mine.pulls) + (labelLeft ? -8 : 10)} y={Math.max(14, y(mine.chance) - 12)} textAnchor={labelLeft ? 'end' : 'start'}>
            내 계획 {mine.pulls}회 · {chancePct(mine.chance)}
          </text>
        )}
        {shown && (
          <>
            <line className="plan-cross" x1={x(shown.pulls)} x2={x(shown.pulls)} y1={CHART.top - 8} y2={y(0)} />
            <circle className="plan-dot" cx={x(shown.pulls)} cy={y(shown.chance)} r={5} />
          </>
        )}
      </svg>
      {shown && (
        <div className="plan-tooltip" style={tipLeft ? { right: width - x(shown.pulls) + 10 } : { left: x(shown.pulls) + 10 }}>
          <strong>{chancePct(shown.chance)}</strong>
          <span>{shown.pulls}회 안에</span>
        </div>
      )}
    </div>
  )
}
