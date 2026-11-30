import { useEffect, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { dayLabel } from '../bluearchive'
import type { BalanceDrop, BalanceSeries } from '../pyroxenePlan'

const DAY_MS = 86_400_000
const CHART = { left: 54, right: 14, top: 24, bottom: 26 }
/** 목표가 이보다 많으면 그래프에 이름을 적지 않는다 (겹쳐서 못 읽는다: 가리키면 나오는 글과 표에 있다) */
const MAX_LABELS = 3
const count = (value: number) => value.toLocaleString()

/** 세로축 눈금 간격: 눈금이 4칸을 넘지 않는 가장 작은 깔끔한 수 (1·2·2.5·5 × 10ⁿ, 적어도 500) */
function gridStep(peak: number): number {
  const rough = Math.max(peak, 1) / 4
  const power = 10 ** Math.floor(Math.log10(rough))
  return Math.max(500, ([1, 2, 2.5, 5].find((times) => times * power >= rough) ?? 10) * power)
}
/** 세로축의 수: 1만부터는 만, 1억부터는 억으로 적는다 (자리가 좁다) */
const axisLabel = (value: number) => (value >= 100_000_000 ? `${count(value / 100_000_000)}억` : value >= 10_000 ? `${count(value / 10_000)}만` : count(value))
/**
 * 글의 어림 너비 (13px 굵은 글자). 재 본 값보다 조금 넉넉하게 잡는다: 한글 12px(재 보면 11.3), 괄호 6px(5.1), ✓·△ 12px, 빈칸 4px,
 * 라틴 대문자는 넓은 것(W·M)까지 쳐서 14px, 그 밖의 글자·숫자·기호는 8px. 모자라게 어림하면 이름이 겹치고, 넘치게 어림하면 적을 수 있는 이름을 못 적는다
 */
const letterWidth = (letter: string) =>
  letter.charCodeAt(0) > 0x2e7f ? 12 : letter === '✓' || letter === '△' ? 12 : letter === ' ' ? 4 : letter === '(' || letter === ')' ? 6 : /[A-Z]/.test(letter) ? 14 : 8
const textWidth = (text: string) => [...text].reduce((sum, letter) => sum + letterWidth(letter), 0)

/** 한국 시간은 늘 UTC+9다 (서머타임이 없다): 날짜 변환을 날마다 부르지 않고 직접 센다 (칸을 고칠 때마다 다시 그린다) */
const KST_MS = 9 * 3_600_000
const kst = (time: number) => new Date(time + KST_MS)
/** 한국 시간으로 며칠째인지 (같은 날인지 견줄 때) */
const dayNumber = (time: number) => Math.floor((time + KST_MS) / DAY_MS)

/**
 * 날짜를 글로: "12월 22일 (화)". 견주는 때(앞뒤의 점이나 줄) 가운데 같은 날짜가 또 있으면 시각도 적는다: "12월 22일 (화) 오전 11시"
 * (같은 날짜에 서로 다른 양이 둘 나오면 어느 것인지 알 수 없다)
 */
function dateText(time: number, others: (number | undefined)[]): string {
  const day = dayLabel(new Date(time).toISOString())
  if (!others.some((other) => other !== undefined && other !== time && dayNumber(other) === dayNumber(time))) return day
  // 정각이 아니면 분까지 적는다 (같은 시의 두 때를 가를 수 있게)
  const minute = kst(time).getUTCMinutes() !== 0
  return `${day} ${new Date(time).toLocaleTimeString('ko-KR', { hour: 'numeric', ...(minute ? { minute: '2-digit' } : {}), timeZone: 'Asia/Seoul' })}`
}

/** 가로축 눈금: 기간이 짧으면 한 주·두 주마다 "12/8", 길면 달이 바뀌는 날마다 "1월" (한국 시간) */
function dateTicks(start: number, end: number): { time: number; label: string }[] {
  const days = (end - start) / DAY_MS
  const ticks: { time: number; label: string }[] = []
  const short = (time: number) => ({ time, label: `${kst(time).getUTCMonth() + 1}/${kst(time).getUTCDate()}` })
  if (days <= 70) {
    const every = days <= 21 ? 7 : 14
    for (let time = start + every * DAY_MS; time <= end; time += every * DAY_MS) ticks.push(short(time))
    // 한 주가 안 되면 마지막 날만 적는다
    if (ticks.length === 0) ticks.push(short(end))
    return ticks
  }
  // 달이 바뀌는 날 (한국 시간 자정)
  const from = kst(start)
  for (let month = from.getUTCMonth() + 1; ; month++) {
    const first = Date.UTC(from.getUTCFullYear(), month, 1) - KST_MS
    if (first > end) break
    ticks.push({ time: first, label: `${kst(first).getUTCMonth() + 1}월` })
  }
  return ticks
}

/** 살펴볼 수 있는 한 때: 하루 간격의 점, 그리고 모집이 끝나는 때 (목표에 쓰면 쓰기 전과 쓴 뒤가 다르다) */
interface Stop {
  time: number
  before: number
  after: number
  drops: number[]
}

/** 목표에 쓰는 것을 글로: "세이아(수영복)에 14,400개" */
const dropText = (drop: BalanceDrop) => `${drop.student}에 ${count(drop.spent)}개`
/** 모자라는 목표: "△ 세이아(수영복): 150회 가운데 144회까지 뽑아요" */
const shortText = (drop: BalanceDrop) => `△ ${drop.student}: ${drop.want}회 가운데 ${drop.pulls}회까지 뽑아요`

/**
 * 날짜별 청휘석 그래프 (선 하나 + 옅은 면): 모이는 대로 올라가고, 목표로 정한 모집이 끝나는 날에 그 목표에 쓰는 만큼 내려간다.
 * 가리키거나 방향키로 움직이면 그날의 양을 보여 준다. 색은 게임 강조색 하나만 쓰고 글자는 글자색을 쓴다. 같은 숫자는 아래 표에도 있다
 */
export function BalanceChart({ series }: { series: BalanceSeries }) {
  const frame = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(520)
  /** 가리키는 때 (stops의 번호). 없으면 목표 이름만 보인다 */
  const [active, setActive] = useState<number | null>(null)

  const stops = useMemo(() => {
    const ends = new Set(series.moments.map((moment) => moment.time))
    const endDays = new Set(series.moments.map((moment) => dayNumber(moment.time)))
    const list: Stop[] = []
    for (const point of series.points) {
      const last = list[list.length - 1]
      if (last && last.time === point.time) {
        last.after = point.balance
        if (point.drop !== null) last.drops.push(point.drop)
        continue
      }
      // 모집이 끝나는 날에는 끝나는 때만 둔다: 그날의 하루 간격 점까지 두면 같은 날짜에 서로 다른 양이 둘 나온다 (표의 수와도 다르다). 오늘은 늘 둔다
      if (list.length > 0 && !ends.has(point.time) && endDays.has(dayNumber(point.time))) continue
      list.push({ time: point.time, before: point.balance, after: point.balance, drops: [] })
    }
    return list
  }, [series])

  /** 그릴 것이 없다 (일정이 하루도 안 남았다) */
  const empty = series.end <= series.start || stops.length < 2
  const dates = useMemo(() => dateTicks(series.start, series.end), [series.start, series.end])

  useEffect(() => {
    const element = frame.current
    if (!element) return
    const update = () => setWidth(Math.max(240, Math.round(element.clientWidth)))
    update()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(update)
    observer.observe(element)
    return () => observer.disconnect()
  }, [empty])

  // 계획이 바뀌어 때의 수가 달라지면 가리키던 곳은 잊는다
  useEffect(() => setActive(null), [stops.length])

  // 가리키는 글이 떠 있을 때 그래프 밖을 누르면 지운다 (손가락으로 누른 글은 손을 떼도 남겨 두는데,
  // 누를 때 그래프에 초점이 가지 않는 브라우저에서는 초점이 나가는 것만으로는 지워지지 않는다)
  const pointing = active !== null
  useEffect(() => {
    if (!pointing) return
    const away = (event: Event) => {
      if (event.target instanceof Node && !frame.current?.contains(event.target)) setActive(null)
    }
    document.addEventListener('pointerdown', away)
    return () => document.removeEventListener('pointerdown', away)
  }, [pointing])

  const height = width < 420 ? 140 : 170
  const span = Math.max(1, series.end - series.start)
  const step = gridStep(series.peak)
  const top = Math.max(step, Math.ceil(series.peak / step) * step)
  const x = (time: number) => CHART.left + ((time - series.start) / span) * (width - CHART.left - CHART.right)
  const y = (balance: number) => height - CHART.bottom - (balance / top) * (height - CHART.top - CHART.bottom)
  const line = series.points.map((point, index) => `${index === 0 ? 'M' : 'L'}${x(point.time).toFixed(1)} ${y(point.balance).toFixed(1)}`).join(' ')
  const area = `${line} L${x(series.end).toFixed(1)} ${y(0).toFixed(1)} L${x(series.start).toFixed(1)} ${y(0).toFixed(1)} Z`
  const levels = Array.from({ length: Math.round(top / step) + 1 }, (_, index) => index * step)
  // 가로축 글: "오늘"과 날짜. 앞의 글과 겹치는 것은 건너뛴다. 오른쪽 끝에 닿는 글(마지막 날)은 끝에 맞춰 적는다 (잘리지 않게)
  const ticks: { at: number; label: string; anchor: 'start' | 'middle' | 'end' }[] = [{ at: x(series.start), label: '오늘', anchor: 'start' }]
  for (const tick of dates) {
    const at = x(tick.time)
    const edge = at > width - 18
    if (at - ticks[ticks.length - 1].at >= (edge ? 60 : 40)) ticks.push({ at, label: tick.label, anchor: edge ? 'end' : 'middle' })
  }

  // 목표 이름은 내려가는 자리 위에 적는다: 오른쪽에, 자리가 없으면 왼쪽에. 다른 목표의 이름으로 읽히지 않을 때만 적는다
  // (앞뒤 목표가 내려가는 자리를 넘지 않고, 앞에 적은 이름과 옆으로 겹치지 않을 때). 못 적은 이름은 가리키면 나오고 표에도 있다
  const labels: { text: string; at: number; top: number; end: boolean }[] = []
  if (series.drops.length <= MAX_LABELS) {
    const times = [...new Set(series.drops.map((drop) => drop.time))]
    const placed: { left: number; right: number }[] = []
    /** 이름을 적은 때 */
    const named = new Set<number>()
    for (const [index, time] of times.entries()) {
      // 같은 날 끝나는 목표는 한 자리에 줄을 나누어 적는다
      const here = series.drops.filter((drop) => drop.time === time)
      const texts = here.map((drop) => `${drop.short > 0 ? '△' : '✓'} ${drop.student}`)
      const wide = Math.max(...texts.map(textWidth))
      const from = index > 0 ? x(times[index - 1]) + 6 : CHART.left
      const until = index + 1 < times.length ? x(times[index + 1]) - 6 : width - 2
      const fits = (left: number) => left >= from && left + wide <= until && !placed.some((other) => left < other.right + 6 && other.left < left + wide + 6)
      const end = !fits(x(time) + 6)
      // 이름은 내려가는 자리의 오른쪽에서 시작하는 것이 보통이다. 왼쪽에 적으면 앞 목표의 오른쪽에 놓이므로,
      // 앞 목표에 이름이 없을 때는 그 목표의 이름으로 읽힌다: 그럴 때는 적지 않는다
      if (end && index > 0 && !named.has(times[index - 1])) continue
      const left = end ? x(time) - 6 - wide : x(time) + 6
      if (!fits(left)) continue
      placed.push({ left, right: left + wide })
      named.add(time)
      // 여러 줄이면 아래로 내려 적는데, 가로축(0의 줄)과 날짜 글을 넘지 않게 위로 올린다
      const first = Math.max(13, Math.min(y(here[0].before) - 8, y(0) - 6 - (texts.length - 1) * 16))
      texts.forEach((text, row) => labels.push({ text, at: end ? left + wide : left, top: first + row * 16, end }))
    }
  }

  const nearest = (clientX: number) => {
    const box = frame.current?.getBoundingClientRect()
    if (!box) return null
    // 아주 좁은 화면에서는 그림이 줄어들어 그려진다: 가리킨 자리를 그림의 자(width)로 바꾼다
    const at = box.width > 0 ? ((clientX - box.left) * width) / box.width : 0
    const time = series.start + ((at - CHART.left) / (width - CHART.left - CHART.right)) * span
    let best = 0
    /** 가까이(6px 안)에 있는, 목표에 쓰는 때 */
    let spend: number | null = null
    const close = (6 / (width - CHART.left - CHART.right)) * span
    for (let index = 0; index < stops.length; index++) {
      const gap = Math.abs(stops[index].time - time)
      if (gap < Math.abs(stops[best].time - time)) best = index
      if (stops[index].drops.length > 0 && gap <= close && (spend === null || gap < Math.abs(stops[spend].time - time))) spend = index
    }
    // 목표에 쓰는 때는 하루 간격의 점 사이에 끼어 있어서 꼭 짚기 어렵다: 그 근처를 가리키면 그때를 보여 준다
    return spend ?? best
  }
  const onPointer = (event: PointerEvent<HTMLDivElement>) => setActive(nearest(event.clientX))
  const onKey = (event: KeyboardEvent<HTMLDivElement>) => {
    const move = (next: number) => {
      event.preventDefault()
      setActive(Math.max(0, Math.min(stops.length - 1, next)))
    }
    // 방향키는 한 칸(하루나 모집이 끝나는 때), Page Up·Down은 일곱 칸. 처음에는 오늘에 있다: 앞으로 누르면 바로 다음 날로 간다
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') move((active ?? 0) + 1)
    else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') move((active ?? 0) - 1)
    else if (event.key === 'PageUp') move((active ?? 0) + 7)
    else if (event.key === 'PageDown') move((active ?? 0) - 7)
    else if (event.key === 'Home') move(0)
    else if (event.key === 'End') move(stops.length - 1)
    else if (event.key === 'Escape') setActive(null)
  }

  if (empty) return null
  const at = active === null ? null : Math.min(active, stops.length - 1)
  const shown = at === null ? null : stops[at]
  const focus = shown ?? stops[0]
  const focusAt = at ?? 0
  const when = dateText(focus.time, [stops[focusAt - 1]?.time, stops[focusAt + 1]?.time])
  /** 그때 목표에 쓰는 것: "16,750개에서 세이아(수영복)에 14,400개 써요" */
  const spending = (stop: Stop) => (stop.drops.length > 0 ? `${count(stop.before)}개에서 ${stop.drops.map((index) => dropText(series.drops[index])).join(', ')} 써요` : null)
  const shorts = (stop: Stop) => stop.drops.map((index) => series.drops[index]).filter((drop) => drop.short > 0)
  // 글은 자리가 넓은 쪽에 쓴다
  const tipLeft = shown ? x(shown.time) > width / 2 : false

  return (
    <div
      ref={frame}
      className="plan-chart pyro-chart"
      role="slider"
      tabIndex={0}
      aria-label="날짜별 청휘석 살펴보기"
      aria-orientation="horizontal"
      aria-valuemin={0}
      aria-valuemax={stops.length - 1}
      aria-valuenow={focusAt}
      aria-valuetext={[`${when} ${count(focus.after)}개`, spending(focus), ...shorts(focus).map(shortText)].filter(Boolean).join(' · ')}
      onPointerMove={onPointer}
      onPointerDown={onPointer}
      // 마우스나 펜이 나가면 글을 지운다. 손가락으로 누른 것은 손을 떼도 남겨 둔다 (읽을 수 있게: 다른 곳을 누르면 지워진다).
      // 누른 채 위아래로 밀어 화면을 넘기기 시작하면(pointercancel) 누른 것이 아니므로 지운다
      onPointerLeave={(event) => {
        if (event.pointerType !== 'touch') setActive(null)
      }}
      onPointerCancel={() => setActive(null)}
      onKeyDown={onKey}
      onBlur={() => setActive(null)}
    >
      <svg width={width} height={height} viewBox={`0 0 ${width} ${height}`} aria-hidden="true" focusable="false">
        {levels.map((level) => (
          <g key={level}>
            <line className="plan-grid" x1={CHART.left} x2={width - CHART.right} y1={y(level)} y2={y(level)} />
            <text className="plan-axis" x={CHART.left - 8} y={y(level)} textAnchor="end" dominantBaseline="middle">
              {axisLabel(level)}
            </text>
          </g>
        ))}
        {ticks.map((tick) => (
          <text key={tick.at} className="plan-axis" x={tick.at} y={height - CHART.bottom + 18} textAnchor={tick.anchor}>
            {tick.label}
          </text>
        ))}
        <path className="plan-area" d={area} />
        <path className="plan-line" d={line} />
        {/* 목표에 쓰고 남는 자리 */}
        {series.drops.map((drop) => (
          <circle key={drop.key} className="plan-dot" cx={x(drop.time)} cy={y(drop.after)} r={4} />
        ))}
        {!shown &&
          labels.map((label) => (
            <text key={label.text + label.at} className="plan-label" x={label.at} y={label.top} textAnchor={label.end ? 'end' : 'start'}>
              {label.text}
            </text>
          ))}
        {shown && (
          <>
            <line className="plan-cross" x1={x(shown.time)} x2={x(shown.time)} y1={CHART.top - 10} y2={y(0)} />
            <circle className="plan-dot" cx={x(shown.time)} cy={y(shown.after)} r={5} />
          </>
        )}
      </svg>
      {shown && (
        <div
          className="plan-tooltip"
          style={tipLeft ? { right: width - x(shown.time) + 10, maxWidth: x(shown.time) - 14 } : { left: x(shown.time) + 10, maxWidth: width - x(shown.time) - 14 }}
        >
          <strong>{count(shown.after)}개</strong>
          <span>{when}</span>
          {spending(shown) && <span>{spending(shown)}</span>}
          {shorts(shown).map((drop) => (
            <span key={drop.key}>{shortText(drop)}</span>
          ))}
        </div>
      )}
    </div>
  )
}

/** 같은 숫자의 표: 오늘, 그리고 모집이 끝나는 날마다 그날 가진 양·목표에 쓰는 양·남는 양 */
export function BalanceTable({ series }: { series: BalanceSeries }) {
  const today = series.points[0]?.balance ?? 0
  /** 오늘(지금) 쓰는 목표가 있으면(이미 시작했고 끝나는 날을 모르는 모집) 그 줄이 "오늘" 줄이다: 오늘 줄을 따로 두면 같은 날에 남는 양이 둘 나온다 */
  const now = series.moments[0]?.time === series.start
  return (
    <details className="stats-table pyro-balance-table">
      <summary>표로 보기</summary>
      <div className="table-scroll" tabIndex={0} role="region" aria-label="날짜별 청휘석 표">
        <table>
          <caption className="visually-hidden">모집이 끝나는 날마다의 청휘석</caption>
          <thead>
            <tr>
              <th scope="col">모집이 끝나는 날</th>
              <th scope="col">그날 가진 양</th>
              <th scope="col">목표에 쓰는 양</th>
              <th scope="col">남는 양</th>
            </tr>
          </thead>
          <tbody>
            {!now && (
              <tr>
                <th scope="row">오늘</th>
                <td>{count(today)}개</td>
                <td>-</td>
                <td>{count(today)}개</td>
              </tr>
            )}
            {series.moments.map((moment, index) => (
              <tr key={moment.time}>
                <th scope="row">{now && index === 0 ? '오늘' : dateText(moment.time, [series.moments[index - 1]?.time, series.moments[index + 1]?.time])}</th>
                <td>{count(moment.before)}개</td>
                <td className="spend">
                  {moment.drops.length > 0
                    ? moment.drops
                        .map((drop) => series.drops[drop])
                        .map((drop) => `${dropText(drop)}${drop.short > 0 ? ` (△ ${drop.want}회 가운데 ${drop.pulls}회)` : ''}`)
                        .join(' · ')
                    : '-'}
                </td>
                <td>{count(moment.after)}개</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
  )
}
