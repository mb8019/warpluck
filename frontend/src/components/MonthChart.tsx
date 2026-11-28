import { useEffect, useId, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { monthLabel, niceMax, type MonthRow } from '../recordStats'

interface Props {
  rows: MonthRow[]
  /** "워프" */
  pullTerm: string
  topLabel: string
  secondLabel: string
}

/** 달 이름을 적는 방식: 이 수까지는 "11월", 그다음은 숫자만, 그다음은 석 달마다, 더 많으면 해만 */
const WITH_UNIT = 8
const EVERY_MONTH = 14
const QUARTERS = 24
/** 한 달 칸의 너비 범위 (px). 좁아져도 이보다 좁아지면 옆으로 민다 */
const MIN_SLOT = 10
const MAX_SLOT = 56

type Tip = { index: number; mode: 'full' | 'left' | 'center' | 'right'; x: number }

/**
 * 달별 뽑기 수 막대 차트. 막대 하나가 한 달이고, 올리거나(마우스) 누르거나(터치) 좌우 화살표로 옮기면 그 달의 숫자를 보여 준다.
 * 같은 숫자는 아래 "표로 보기"에도 있다
 */
export function MonthChart({ rows, pullTerm, topLabel, secondLabel }: Props) {
  const captionId = useId()
  const frame = useRef<HTMLDivElement>(null)
  const scroller = useRef<HTMLDivElement>(null)
  const plot = useRef<HTMLDivElement>(null)
  const columns = useRef<(HTMLDivElement | null)[]>([])
  const [tip, setTip] = useState<Tip | null>(null)
  /** 화살표로 옮긴 달을 화면 낭독기에 읽어 준다 */
  const [spoken, setSpoken] = useState('')

  // 달이 많아 옆으로 밀리면 최근 달이 보이게 오른쪽 끝에서 시작한다
  useEffect(() => {
    const element = scroller.current
    if (element) element.scrollLeft = element.scrollWidth
  }, [rows.length, rows[0]?.month])

  if (rows.length === 0) return null
  const peak = rows.reduce((best, row, index) => (row.pulls > rows[best].pulls ? index : best), 0)
  const top = niceMax(rows[peak].pulls)
  const dense = rows.length > EVERY_MONTH
  const last = rows.length - 1
  const labelLast = last !== peak && rows[last].pulls > 0 && last - peak >= (dense ? 4 : 2)
  const height = (row: MonthRow) => (row.pulls / top) * 100
  const describe = (row: MonthRow) =>
    `${monthLabel(row.month)}: ${row.pulls.toLocaleString()}회, ${topLabel} ${row.top}개, ${secondLabel} ${row.second}개`

  /** 해를 적을 칸: 1월마다, 그리고 맨 앞 달 (바로 뒤 1월의 글자와 겹치지 않을 때) */
  const yearOf = (row: MonthRow, index: number) => {
    const month = Number(row.month.slice(5, 7))
    if (month === 1) return row.month.slice(0, 4)
    if (index !== 0) return ''
    const untilJanuary = 13 - month
    return untilJanuary >= rows.length || untilJanuary >= (dense ? 4 : 2) ? row.month.slice(0, 4) : ''
  }

  /** 그 달의 말풍선 자리를 잡는다. 좁은 화면에서는 차트 위에 한 줄로 */
  const place = (index: number) => {
    const box = frame.current?.getBoundingClientRect()
    const column = columns.current[index]?.getBoundingClientRect()
    if (!box || !column) return
    const center = column.left + column.width / 2 - box.left
    const ratio = center / box.width
    const mode = box.width < 420 ? 'full' : ratio < 0.3 ? 'left' : ratio > 0.7 ? 'right' : 'center'
    const x = mode === 'left' ? column.left - box.left : mode === 'right' ? column.right - box.left : center
    setTip({ index, mode, x: Math.round(Math.min(box.width, Math.max(0, x))) })
  }

  const indexAt = (event: PointerEvent) => {
    const box = plot.current?.getBoundingClientRect()
    if (!box || box.width === 0) return null
    return Math.min(last, Math.max(0, Math.floor(((event.clientX - box.left) / box.width) * rows.length)))
  }

  const point = (event: PointerEvent) => {
    const index = indexAt(event)
    if (index !== null && index !== tip?.index) place(index)
  }

  const onKey = (event: KeyboardEvent) => {
    const from = tip?.index ?? last
    const next =
      event.key === 'ArrowLeft' ? from - 1 : event.key === 'ArrowRight' ? from + 1 : event.key === 'Home' ? 0 : event.key === 'End' ? last : null
    if (next === null) return
    event.preventDefault()
    // 아직 고른 달이 없을 때 화살표를 누르면 마지막 달부터 시작한다
    const arrow = event.key === 'ArrowLeft' || event.key === 'ArrowRight'
    const index = Math.min(last, Math.max(0, !tip && arrow ? from : next))
    columns.current[index]?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
    place(index)
    setSpoken(describe(rows[index]))
  }

  const template = { gridTemplateColumns: `repeat(${rows.length}, minmax(${MIN_SLOT}px, 1fr))`, maxWidth: `${rows.length * MAX_SLOT}px` }
  const shown = tip && tip.index <= last ? rows[tip.index] : null

  return (
    <figure className="month-chart" aria-labelledby={captionId}>
      <figcaption id={captionId}>달별 {pullTerm} 수</figcaption>
      <div className="mc-frame" ref={frame}>
        <div className="mc-axis" aria-hidden="true">
          <span>{top.toLocaleString()}</span>
          <span>{(top / 2).toLocaleString()}</span>
          <span>0</span>
        </div>
        <div className="mc-scroll" ref={scroller} onScroll={() => tip && place(tip.index)}>
          <div className="mc-inner">
            <div
              className="mc-plot"
              ref={plot}
              style={template}
              role="group"
              tabIndex={0}
              aria-label={`달별 ${pullTerm} 수 차트. 좌우 화살표로 달을 옮겨 가며 볼 수 있어요. 같은 숫자가 아래 표로 보기에 있어요.`}
              onPointerMove={point}
              onPointerDown={point}
              onPointerLeave={(event) => {
                // 터치는 손을 떼도 남겨 두고, 다른 곳을 누르면(초점이 떠나면) 지운다
                if (event.pointerType === 'mouse') setTip(null)
              }}
              onFocus={(event) => {
                // 탭으로 들어왔을 때만 마지막 달을 보여 준다 (눌러서 들어오면 누른 달이 이미 잡혀 있다)
                if (!tip && event.target.matches(':focus-visible')) place(last)
              }}
              onBlur={() => setTip(null)}
              onKeyDown={onKey}
            >
              {rows.map((row, index) => (
                <div
                  key={row.month}
                  className={tip?.index === index ? 'mc-column on' : 'mc-column'}
                  ref={(element) => {
                    columns.current[index] = element
                  }}
                >
                  {(index === peak || (index === last && labelLast)) && row.pulls > 0 && (
                    <span className="mc-value" style={{ bottom: `${height(row)}%` }}>
                      {row.pulls.toLocaleString()}
                    </span>
                  )}
                  <span className={row.pulls > 0 ? 'mc-bar' : 'mc-bar empty'} style={{ height: `${height(row)}%` }} />
                </div>
              ))}
            </div>
            <div className="mc-labels" style={template} aria-hidden="true">
              {rows.map((row, index) => {
                const year = yearOf(row, index)
                const month = Number(row.month.slice(5, 7))
                return (
                  <div key={row.month} className="mc-label">
                    {(!dense || (rows.length <= QUARTERS && month % 3 === 1)) && (
                      <span className="mc-month">
                        {month}
                        {rows.length <= WITH_UNIT && '월'}
                      </span>
                    )}
                    {dense && month === 1 && <span className="mc-tick" />}
                    {year && <span className={index >= rows.length - 3 && index > 2 ? 'mc-year end' : 'mc-year'}>{year}</span>}
                  </div>
                )
              })}
            </div>
          </div>
        </div>
        {shown && tip && (
          <div className={`mc-tip ${tip.mode}`} style={tip.mode === 'full' ? undefined : { left: `${tip.x}px` }} aria-hidden="true">
            <span className="mc-tip-month">{monthLabel(shown.month)}</span>
            <b>{shown.pulls.toLocaleString()}회</b>
            <span>
              {topLabel} {shown.top}개 · {secondLabel} {shown.second}개
            </span>
          </div>
        )}
      </div>
      <p className="visually-hidden" aria-live="polite">
        {spoken}
      </p>
    </figure>
  )
}
