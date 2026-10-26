import { useEffect, useMemo, useRef, useState, type CSSProperties, type FormEvent } from 'react'
import { calculateRecruitmentLuck, fetchFutures } from '../api'
import {
  HALF_PITY,
  HARD_PITY,
  MAX_STACK_PICKUPS,
  PYROXENE_PER_PULL,
  STACK_LABEL,
  STACK_NOTE,
  loadRecord,
  newEntryId,
  paidPulls,
  saveRecord,
  type PickupEntry,
  type RecruitmentRecord,
  type StackRecord,
} from '../bluearchive'
import { grade, percent, plainLuck, toneOfPity } from '../format'
import type { LuckScore, RecruitmentLuck, RecruitmentStack, StackKind } from '../types'

const KINDS: StackKind[] = ['NORMAL', 'SPECIAL']

/** 스택 막대: 200칸을 10스택마다 끊어 그리고 100스택(★3 확정)에 눈금을 둔다 */
function StackBar({ stack }: { stack: number }) {
  return (
    <span className="pity-bar" aria-hidden="true" style={{ '--seg': `${(10 / HARD_PITY) * 100}%` } as CSSProperties}>
      <span className={`pity-fill ${toneOfPity(stack, HALF_PITY)}`} style={{ width: `${(stack / HARD_PITY) * 100}%` }} />
      <span className="soft-tick" style={{ left: `${(HALF_PITY / HARD_PITY) * 100}%` }} />
    </span>
  )
}

/** 100번째 모집의 50% 결과 */
function stackTag(stack: number): { label: string; tone: string } | null {
  if (stack === HALF_PITY) return { label: '100스택 50% 성공', tone: 'won' }
  if (stack === HARD_PITY) return { label: '200스택 확정', tone: 'guaranteed' }
  if (stack > HALF_PITY) return { label: '100스택 50% 실패', tone: 'lost' }
  return null
}

/** 미래시에 나온 픽업 학생 이름 (입력 칸 자동 완성용). 받지 못하면 빈 목록 */
function useStudentNames(): string[] {
  const [names, setNames] = useState<string[]>([])
  useEffect(() => {
    let current = true
    fetchFutures()
      .then((schedule) => {
        if (!current) return
        const all = schedule.contents.flatMap((content) => content.recruitments.filter((r) => r.pickup).map((r) => r.student))
        setNames([...new Set(all)].sort((a, b) => a.localeCompare(b, 'ko')))
      })
      .catch(() => undefined)
    return () => {
      current = false
    }
  }, [])
  return names
}

/**
 * 블루 아카이브 모집 운 계산기. 기록 API가 없어서 픽업 학생이 나온 스택을 직접 적는다.
 * 기록은 이 브라우저에만 저장하고, 계산할 때는 스택 숫자만 보낸다
 */
export function RecruitmentCalculator() {
  const [record, setRecord] = useState<RecruitmentRecord>(loadRecord)
  const [kind, setKind] = useState<StackKind>('NORMAL')
  const [result, setResult] = useState<RecruitmentLuck | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const students = useStudentNames()

  useEffect(() => saveRecord(record), [record])

  const hasData = KINDS.some((k) => record[k].pickups.length > 0 || record[k].current > 0)
  // 계산에 쓰는 값만 모은 열쇠: 학생 이름만 고쳤을 때는 다시 계산하지 않는다
  const requestKey = JSON.stringify(KINDS.map((k) => ({ kind: k, pickups: record[k].pickups.map((p) => p.stack), current: record[k].current })))

  useEffect(() => {
    if (!hasData) {
      setResult(null)
      setError(null)
      setLoading(false)
      return
    }
    // 고칠 때마다 잠깐 기다렸다가 다시 계산한다 (앞 요청은 취소)
    const controller = new AbortController()
    setLoading(true)
    const timer = setTimeout(() => {
      calculateRecruitmentLuck(JSON.parse(requestKey), controller.signal)
        .then((luck) => {
          if (controller.signal.aborted) return
          setResult(luck)
          setError(null)
        })
        .catch((e: Error) => {
          if (!controller.signal.aborted) setError(e.message)
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false)
        })
    }, 350)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [requestKey, hasData])

  const updateStack = (target: StackKind, change: (stack: StackRecord) => StackRecord) =>
    setRecord((all) => ({ ...all, [target]: change(all[target]) }))

  return (
    <>
      <section className="card recruit-input" aria-labelledby="recruit-title">
        <div className="card-head">
          <h2 id="recruit-title">모집 스택 기록</h2>
          <span className="badge subtle">이 브라우저에만 저장</span>
        </div>
        <div className="tabs" role="tablist" aria-label="모집 스택 종류">
          {KINDS.map((value) => (
            <button
              key={value}
              id={`stack-tab-${value}`}
              type="button"
              role="tab"
              aria-selected={kind === value}
              aria-controls="stack-panel"
              className={kind === value ? 'tab active' : 'tab'}
              onClick={() => setKind(value)}
            >
              {STACK_LABEL[value]}
              <span className="tab-count">{record[value].pickups.length}</span>
            </button>
          ))}
        </div>
        <StackEditor
          key={kind}
          kind={kind}
          stack={record[kind]}
          students={students}
          onChange={(change) => updateStack(kind, change)}
        />
      </section>

      {!hasData && (
        <p className="card muted">
          픽업 학생이 나온 스택을 하나 이상 적거나 지금 스택을 넣으면, 같은 만큼 모집한 선생님들 사이에서 내 운이 상위 몇 %인지
          계산해요.
        </p>
      )}

      {hasData && error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}

      {hasData && result && (
        <section className="results" aria-label="결과" aria-busy={loading}>
          <RecruitmentSummary luck={result} />
          <div className="banner-grid">
            {result.stacks
              .filter((stack) => stack.luck || stack.current > 0)
              .map((stack) => (
                <StackCard key={stack.kind} stack={stack} />
              ))}
          </div>
        </section>
      )}
      {hasData && !result && !error && <p className="card muted">계산하는 중이에요…</p>}

      <CostCard record={record} onMileage={(mileage) => setRecord((all) => ({ ...all, mileage }))} />
    </>
  )
}

interface EditorProps {
  kind: StackKind
  stack: StackRecord
  students: string[]
  onChange: (change: (stack: StackRecord) => StackRecord) => void
}

/** 한 스택의 지금 스택과 픽업 기록 */
function StackEditor({ kind, stack, students, onChange }: EditorProps) {
  const [student, setStudent] = useState('')
  const [count, setCount] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const countRef = useRef<HTMLInputElement>(null)
  const full = stack.pickups.length >= MAX_STACK_PICKUPS
  // 최근 기록이 위로
  const entries = useMemo(() => [...stack.pickups].reverse(), [stack.pickups])

  const add = (event: FormEvent) => {
    event.preventDefault()
    const value = Number(count)
    if (!Number.isInteger(value) || value < 1 || value > HARD_PITY) {
      setFormError(`나온 스택은 1~${HARD_PITY} 사이 숫자로 적어 주세요.`)
      countRef.current?.focus()
      return
    }
    const entry: PickupEntry = { id: newEntryId(), student: student.trim().slice(0, 40), stack: value }
    onChange((current) => ({ ...current, pickups: [...current.pickups, entry].slice(-MAX_STACK_PICKUPS) }))
    setStudent('')
    setCount('')
    setFormError(null)
    countRef.current?.focus()
  }

  const setCurrent = (raw: string) => {
    const value = Math.round(Number(raw))
    onChange((current) => ({ ...current, current: Number.isFinite(value) ? Math.min(HARD_PITY - 1, Math.max(0, value)) : 0 }))
  }

  const clear = () => {
    if (window.confirm(`${STACK_LABEL[kind]} 기록을 모두 지울까요?`)) onChange(() => ({ pickups: [], current: 0 }))
  }

  return (
    <div className="tab-body" id="stack-panel" role="tabpanel" aria-labelledby={`stack-tab-${kind}`}>
      <p className="hint">
        {STACK_NOTE[kind]}에서 쌓이는 스택이에요. {kind === 'NORMAL' ? '특별 스택과' : '일반 모집 스택과'} 따로 세고, 모집 기간이
        끝나도 다음 모집으로 이어져요.
      </p>

      <label className="field-label" htmlFor="current-stack">
        지금 스택
      </label>
      <div className="inline-field">
        <input
          id="current-stack"
          className="text-input number-input"
          type="number"
          inputMode="numeric"
          min={0}
          max={HARD_PITY - 1}
          value={stack.current}
          onChange={(event) => setCurrent(event.target.value)}
        />
        <span className="muted">마지막 픽업 학생 이후 쌓인 스택 (모집 화면의 숫자)</span>
      </div>

      <form className="pickup-form" onSubmit={add} noValidate>
        <div className="pickup-fields">
          <label className="pickup-field">
            <span className="field-label">학생 (선택)</span>
            <input
              className="text-input name-input"
              type="text"
              list="ba-students"
              maxLength={40}
              placeholder="예: 호시노"
              value={student}
              onChange={(event) => setStudent(event.target.value)}
            />
          </label>
          <label className="pickup-field">
            <span className="field-label">나온 스택</span>
            <input
              ref={countRef}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={1}
              max={HARD_PITY}
              placeholder="1~200"
              value={count}
              aria-invalid={formError !== null}
              aria-describedby={formError ? 'pickup-error' : undefined}
              onChange={(event) => setCount(event.target.value)}
            />
          </label>
          <button type="submit" className="primary" disabled={full}>
            기록 추가
          </button>
        </div>
        {students.length > 0 && (
          <datalist id="ba-students">
            {students.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
        )}
        {formError && (
          <p id="pickup-error" className="error" role="alert">
            {formError}
          </p>
        )}
        {full && <p className="hint">한 스택에 {MAX_STACK_PICKUPS}개까지 적을 수 있어요.</p>}
      </form>

      {entries.length > 0 && (
        <ul className="pulls stack-list" aria-label={`${STACK_LABEL[kind]} 픽업 기록`}>
          {entries.map((entry) => {
            const tag = stackTag(entry.stack)
            const name = entry.student || '이름 없음'
            return (
              <li key={entry.id} className="pull stack-row">
                <span className="pull-name">
                  <span className={entry.student ? 'pull-label' : 'pull-label muted'}>{name}</span>
                  {tag && <span className={`tag ${tag.tone}`}>{tag.label}</span>}
                </span>
                <StackBar stack={entry.stack} />
                <span className="pull-pity">
                  {entry.stack}
                  <span className="unit">스택</span>
                </span>
                <button
                  type="button"
                  className="ghost small"
                  aria-label={`${name} ${entry.stack}스택 기록 지우기`}
                  onClick={() => onChange((current) => ({ ...current, pickups: current.pickups.filter((p) => p.id !== entry.id) }))}
                >
                  지우기
                </button>
              </li>
            )
          })}
        </ul>
      )}

      <ul className="hint how-to">
        <li>
          10회 모집이면 모집하기 전 스택에 그 안에서 몇 번째였는지 더해요. 예: 스택 37에서 10회 모집의 4번째 → <b>41</b>
        </li>
        <li>100번째는 ★3 확정에 50%로 픽업 학생, 200번째는 픽업 학생 확정이에요. 그때 나왔으면 100·200으로 적어요.</li>
        <li>11월 10일 개편 전(모집 포인트) 기록은 구조가 달라서 넣지 않는 게 정확해요.</li>
      </ul>

      {(stack.pickups.length > 0 || stack.current > 0) && (
        <button type="button" className="danger clear-stack" onClick={clear}>
          {STACK_LABEL[kind]} 모두 지우기
        </button>
      )}
    </div>
  )
}

/** 결과 첫 칸: 두 스택을 합친 운 */
function RecruitmentSummary({ luck }: { luck: RecruitmentLuck }) {
  const score = luck.overall
  if (!score) return null
  const { label, tone } = grade(score.topPercent)
  const diff = score.averagePity === null ? null : score.expectedAveragePity - score.averagePity
  return (
    <section className="card summary" aria-labelledby="summary-title">
      <div className="summary-head">
        <p className="eyebrow">블루 아카이브 모집 운</p>
        <span className={`badge ${tone}`}>{label}</span>
      </div>
      <p id="summary-title" className={`summary-percent ${tone}`}>
        {percent(score.topPercent)}
      </p>
      <p className="summary-sentence">{plainLuck(score.topPercent)}</p>
      <div className="scale" aria-hidden="true">
        <div className="scale-track">
          <span className={`scale-marker ${tone}`} style={{ left: `${Math.min(98, Math.max(2, score.topPercent))}%` }} />
        </div>
        <div className="scale-labels">
          <span>운 좋음</span>
          <span>평균</span>
          <span>운 나쁨</span>
        </div>
      </div>
      <dl className="summary-stats">
        <div>
          <dt>계산한 모집</dt>
          <dd>{score.pulls.toLocaleString()}회</dd>
        </div>
        <div>
          <dt>픽업 학생</dt>
          <dd>{score.fiveStarCount}명</dd>
        </div>
        <div>
          <dt>평균 스택</dt>
          <dd>
            {score.averagePity === null ? '–' : `${score.averagePity}`}
            <span className="sub">기대 {score.expectedAveragePity}</span>
          </dd>
        </div>
        {diff !== null && (
          <div>
            <dt>기대보다</dt>
            <dd className={diff >= 0 ? 'good' : 'bad'}>
              {Math.abs(diff).toFixed(1)}스택 {diff >= 0 ? '빨리' : '늦게'}
            </dd>
          </div>
        )}
      </dl>
    </section>
  )
}

function verdictOf(luck: LuckScore | null, current: number): string | null {
  if (!luck) return null
  if (luck.averagePity === null) return `아직 픽업 학생 없이 ${current}스택째예요.`
  const diff = luck.expectedAveragePity - luck.averagePity
  return `픽업 학생 평균 ${luck.averagePity}스택 · 기대 ${luck.expectedAveragePity}스택보다 ${Math.abs(diff).toFixed(1)}스택 ${diff >= 0 ? '빨랐어요' : '늦었어요'}`
}

/** 스택 하나의 결과 */
function StackCard({ stack }: { stack: RecruitmentStack }) {
  const { luck, halfPity, current } = stack
  const tone = luck ? grade(luck.topPercent).tone : null
  const verdict = verdictOf(luck, current)
  return (
    <section className="card banner" aria-labelledby={`stack-title-${stack.kind}`}>
      <header className="banner-head">
        <div>
          <h3 id={`stack-title-${stack.kind}`}>{stack.label}</h3>
          {verdict && <p className="banner-verdict">{verdict}</p>}
        </div>
        {luck && tone && <span className={`badge large ${tone}`}>{percent(luck.topPercent)}</span>}
      </header>
      <dl className="stats">
        <div>
          <dt>계산한 모집</dt>
          <dd>{(luck?.pulls ?? current).toLocaleString()}회</dd>
        </div>
        <div>
          <dt>픽업 학생</dt>
          <dd>{stack.pickups}명</dd>
        </div>
        {halfPity && (
          <div>
            <dt>100스택 50%</dt>
            <dd>
              {halfPity.played}전 {halfPity.won}승<span className="sub">승률 {percent(halfPity.topPercent)}</span>
            </dd>
          </div>
        )}
      </dl>
      <div className="current-pity">
        <div className="current-pity-text">
          <span className="current-pity-now">
            지금 <b>{current}스택</b>
          </span>
          <span className="current-pity-limits">
            {current < HALF_PITY ? `★3 확정까지 ${HALF_PITY - current}회 · ` : ''}픽업 확정까지 {HARD_PITY - current}회
          </span>
        </div>
        <StackBar stack={current} />
      </div>
    </section>
  )
}

/** 지금 스택에서 100·200스택까지 드는 청휘석. 이번 기간 모집 마일리지의 10회 모집 티켓을 먼저 쓴다고 본다 */
function CostCard({ record, onMileage }: { record: RecruitmentRecord; onMileage: (mileage: number) => void }) {
  const rows = KINDS.map((kind) => {
    const current = record[kind].current
    const targets = [
      ...(current < HALF_PITY ? [{ label: '100스택', note: '★3 확정', pulls: HALF_PITY - current }] : []),
      { label: '200스택', note: '픽업 확정', pulls: HARD_PITY - current },
    ]
    return { kind, current, targets }
  })
  return (
    <section className="card cost" aria-labelledby="cost-title">
      <div className="card-head">
        <h2 id="cost-title">확정까지 청휘석</h2>
      </div>
      <div className="inline-field">
        <label className="field-label" htmlFor="mileage">
          이번 기간 모집 마일리지
        </label>
        <input
          id="mileage"
          className="text-input number-input"
          type="number"
          inputMode="numeric"
          min={0}
          max={9999}
          value={record.mileage}
          onChange={(event) => {
            const value = Math.round(Number(event.target.value))
            onMileage(Number.isFinite(value) ? Math.min(9999, Math.max(0, value)) : 0)
          }}
        />
      </div>
      <table className="cost-table">
        <thead>
          <tr>
            <th scope="col">목표</th>
            <th scope="col">모집</th>
            <th scope="col">청휘석</th>
          </tr>
        </thead>
        {rows.map(({ kind, current, targets }) => (
          <tbody key={kind}>
            <tr className="cost-group">
              <th scope="colgroup" colSpan={3}>
                {STACK_LABEL[kind]} <span className="muted">· 지금 {current}스택</span>
              </th>
            </tr>
            {targets.map((target) => {
              const { paid, free } = paidPulls(target.pulls, record.mileage)
              return (
                <tr key={target.label}>
                  <th scope="row">
                    {target.label}
                    <span className="sub">{target.note}</span>
                  </th>
                  <td>
                    {target.pulls}회{free > 0 && <span className="sub">티켓 {free}회 포함</span>}
                  </td>
                  <td className="cost-value">{(paid * PYROXENE_PER_PULL).toLocaleString()}</td>
                </tr>
              )
            })}
          </tbody>
        ))}
      </table>
      <p className="hint">
        모집 1회에 청휘석 {PYROXENE_PER_PULL}개로 계산했어요. 모집 마일리지는 모집 1회마다 1씩 쌓이고, 초회 보상의 70·130·150·170·270·330·350·370
        마일리지에서 10회 모집 티켓이 나와요. 마일리지는 같은 기간의 일반·특별·페스 모집이 함께 쓰고 기간이 끝나면 0으로 돌아가서,
        두 스택을 같은 기간에 모두 채우면 티켓은 한 번만 받아요.
      </p>
    </section>
  )
}
