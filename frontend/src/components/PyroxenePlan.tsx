import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { fetchFutures } from '../api'
import { daysFromToday, HARD_PITY, loadRecord, paidPulls, PYROXENE_PER_PULL, recruitmentLabel, STACK_LABEL, studentIcon } from '../bluearchive'
import { useIconIndex } from '../icons'
import {
  ARENA_RANKS,
  averagePulls,
  balanceSeries,
  chosenTargets,
  DEFAULT_INCOME,
  goalAdvice,
  incomeTimes,
  loadSettings,
  MAX_CHOSEN,
  MAX_INCOME,
  MAX_PYROXENE,
  MAX_TICKETS,
  monthlyEstimate,
  PACKS,
  packTotal,
  pickupChance,
  planRows,
  plansByTarget,
  planTargets,
  RAID_SCORE,
  RAID_TIERS,
  raidTotal,
  saveSettings,
  type GoalAdvice,
  type GoalPlan,
  type Income,
  type PackKind,
  type PlanRow,
  type PlanSettings,
  type PlanTarget,
} from '../pyroxenePlan'
import type { FutureSchedule } from '../types'
import { BalanceChart, BalanceTable } from './BalanceChart'
import { ItemIcon } from './ItemIcon'
import { pageHash } from './Navigation'
import './PyroxenePlan.css'
import { dayLabel } from '../time'

const PACK_KINDS = Object.keys(PACKS) as PackKind[]
/** 처음에 보여 주는 기간 묶음 수 (나머지는 "더 보기") */
const FIRST_GROUPS = 4
const count = (value: number) => value.toLocaleString()
/** 확률을 글로: 0~1 → "약 76%". 확정(200스택에 닿음)만 "확정"이라 하고, 그 밖에는 99%를 넘겨 적지 않는다 */
const chanceText = (chance: number) => (chance >= 1 ? '확정' : `약 ${Math.min(99, Math.round(chance * 100))}%`)

const clamp = (text: string, max: number) => {
  const parsed = Math.round(Number(text))
  return Number.isFinite(parsed) ? Math.min(max, Math.max(0, parsed)) : 0
}

/** 글자를 지우기만 한 것인지 (before에서 몇 글자를 빼면 after가 된다) */
const erased = (before: string, after: string) => {
  if (after.length >= before.length) return false
  let at = 0
  for (const letter of before) if (at < after.length && after[at] === letter) at++
  return at === after.length
}

interface InputProps {
  id: string
  /** 보이는 label이 없을 때 읽어 줄 이름 */
  label?: string
  describedBy?: string
  value: number
  /** 가장 작은 값 (기본 0). 이보다 작게 적혀 있는 동안은(지우고 다시 적는 중) 값을 바꾸지 않고, 칸을 떠나면 전의 값으로 돌린다 */
  min?: number
  max: number
  step?: number
  onChange: (value: number) => void
}

/** 숫자 칸: 비워 둘 수 있고(0으로 본다), 범위를 넘으면 범위 안으로 */
function NumberInput({ id, label, describedBy, value, min = 0, max, step, onChange }: InputProps) {
  const [text, setText] = useState(value === 0 ? '' : String(value))
  const [seen, setSeen] = useState(value)
  /** 칸에 들어올 때의 값, 또는 그 뒤에 적어 넣은 값 (지우는 동안 지나간 값은 아니다) */
  const entered = useRef(value)
  // 값이 밖에서 바뀌면(단추로 채우기, 천장까지 남은 횟수가 줄어든 경우) 칸도 그 값으로 채운다.
  // 적힌 글이 이미 그 값이면 그대로 둔다 (내가 치는 중인 글은 건드리지 않는다)
  if (seen !== value) {
    setSeen(value)
    if (Math.round(Number(text)) !== value) setText(value === 0 ? '' : String(value))
  }
  return (
    <input
      id={id}
      className="text-input number-input"
      type="number"
      inputMode="numeric"
      min={min}
      max={max}
      step={step}
      // 비어 있을 때는 지금 계산에 쓰는 값을 흐리게 보여 준다 (가장 작은 값이 있는 칸은 0이 아니다)
      placeholder={min > 0 ? String(value) : '0'}
      value={text}
      aria-label={label}
      aria-describedby={describedBy}
      onChange={(event) => {
        const typed = event.target.value
        // 가장 큰 값을 넘겨 적으면 적힌 수도 바로 그 값으로 바꾼다 (적힌 수와 계산이 따로 놀지 않게)
        setText(Number(typed) > max ? String(max) : typed)
        const next = clamp(typed, max)
        if (next < min) return
        if (!erased(text, typed)) entered.current = next
        onChange(next)
      }}
      onFocus={() => {
        entered.current = value
      }}
      onBlur={(event) => {
        // 숫자가 아닌 글("-", "e")만 적혀 있으면 지운다 (값은 0인데 글이 남아 보인다)
        if (event.target.validity.badInput) event.target.value = ''
        // 가장 작은 값보다 작게(비워) 둔 채 떠나면 지우기 전의 값으로 돌린다: 한 글자씩 지우는 동안 지나간 값(150 → 15 → 1)이 남지 않게
        const back = clamp(text, max) < min ? Math.min(max, entered.current) : value
        if (back !== value) onChange(back)
        setText(back === 0 ? '' : String(back))
      }}
    />
  )
}

interface FieldProps extends Omit<InputProps, 'id' | 'describedBy'> {
  label: string
  note?: string
}

function NumberField({ label, note, ...input }: FieldProps) {
  const id = useId()
  return (
    <div className="plan-field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <NumberInput id={id} describedBy={note ? `${id}-note` : undefined} {...input} />
      {note && (
        <span className="plan-note" id={`${id}-note`}>
          {note}
        </span>
      )}
    </div>
  )
}

interface IncomeFieldProps extends Omit<InputProps, 'id' | 'describedBy' | 'max'> {
  label: string
  /** "하루", "한 시즌" */
  per: string
  /** 단추들 (등급·순위로 채우기). 있으면 한 줄을 다 쓴다 */
  children?: ReactNode
}

/** 수입 한 칸: 이름, 숫자 칸과 단위, 그리고 있으면 채우는 단추들. 설명은 아래 "숫자는 이렇게 정했어요"에 모아 둔다 */
function IncomeField({ label, per, children, ...input }: IncomeFieldProps) {
  const id = useId()
  return (
    <div className={children ? 'pyro-income-field wide' : 'pyro-income-field'}>
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <span className="pyro-income-amount">
        <NumberInput id={id} describedBy={`${id}-per`} max={MAX_INCOME} {...input} />
        <span className="pyro-income-per" id={`${id}-per`}>
          개 / {per}
        </span>
      </span>
      {children}
    </div>
  )
}

/** "11월 24일 (화) ~ 12월 1일 (화) · 3일 남음" */
function whenLabel(target: PlanTarget, now: number): string {
  const { since, until, started } = target
  const range = `${dayLabel(since)}${until ? ` ~ ${dayLabel(until)}` : ' ~'}`
  if (started) {
    if (!until) return `${range} · 진행 중`
    const left = daysFromToday(until, now)
    return `${range} · ${left <= 0 ? '오늘 끝나요' : `${left}일 남음`}`
  }
  const ahead = daysFromToday(since, now)
  return `${range} · ${ahead <= 0 ? '오늘 시작' : ahead === 1 ? '내일 시작' : `${ahead}일 뒤 시작`}`
}

/**
 * 블루 아카이브 청휘석 계획: 지금 가진 청휘석과 앞으로 모으는 청휘석으로, 미래시의 픽업 모집마다 천장(200스택)까지 갈 수 있는지 본다.
 * 모으는 양은 항목별로 적는다 (일일·주간 임무, 전술 대회, 총력전, 대결전, 이벤트): 순위에 따라 다른 값은 고쳐 쓴다.
 * 월간 패키지는 안 산 것이 기본이고, 샀으면 단추로 켠다. 적은 값은 이 브라우저에만 저장한다
 */
export function PyroxenePlan() {
  const [settings, setSettings] = useState<PlanSettings>(loadSettings)
  const [record] = useState(loadRecord)
  const [schedule, setSchedule] = useState<FutureSchedule | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [all, setAll] = useState(false)
  /** 이번에 펼쳐 보인 기간 수: 뒤쪽 목표를 빼도 줄이지 않는다 (방금 누른 단추가 있는 줄이 눈앞에서 사라지지 않게) */
  const [kept, setKept] = useState(FIRST_GROUPS)
  const icons = useIconIndex('bluearchive', true)
  const list = useRef<HTMLElement>(null)
  /** 방금 누른 "뽑을게요" 단추의 모집 (다시 그린 뒤 초점을 돌려 줄 것) */
  const pressed = useRef<string | null>(null)

  // 고르면 그 학생이 묶인 줄에서 떨어져 나오거나 다시 묶이면서 단추가 새로 그려진다: 누른 단추에 초점을 다시 준다
  // (키보드로 누른 사람이 목록 처음으로 돌아가지 않게)
  useEffect(() => {
    const key = pressed.current
    if (key === null) return
    pressed.current = null
    const button = [...(list.current?.querySelectorAll<HTMLButtonElement>('.pyro-choose') ?? [])].find((each) => each.dataset.target === key)
    if (button && document.activeElement !== button) button.focus()
  })

  useEffect(() => {
    let current = true
    fetchFutures()
      .then((result) => current && setSchedule(result))
      .catch((e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [])

  const update = (change: Partial<PlanSettings>) => {
    const next = { ...settings, ...change }
    setSettings(next)
    saveSettings(next)
  }

  const { income } = settings
  const earn = (change: Partial<Income>) => update({ income: { ...income, ...change } })
  const now = Date.now()
  const times = schedule ? incomeTimes(schedule) : null
  const monthly = monthlyEstimate(settings, times)
  /** 하루에 모으는 양 (대결전 티켓은 그 횟수만큼의 청휘석으로 친다) */
  const perDay = (monthly.pyroxene + monthly.ticketPulls * PYROXENE_PER_PULL) / 30
  const ceiling = paidPulls(HARD_PITY, 0)
  const ceilingCost = ceiling.paid * PYROXENE_PER_PULL
  const targets = schedule ? planTargets(schedule, now) : []
  const rows = planRows(targets, settings, record, now, times)
  const chosen = rows.filter((row) => row.chosen)
  /** 날짜별 잔고 (일정을 받았고, 그릴 날이 남아 있을 때만: 모집이 모두 시작했고 끝나는 날을 모르면 그릴 것이 없다) */
  const series = targets.length > 0 ? balanceSeries(targets, settings, record, now, times) : null
  const balance = series && series.end > series.start ? series : null
  // 같은 기간(시작·끝이 같은 모집)끼리 묶는다
  const groups: PlanRow[][] = []
  for (const row of rows) {
    const last = groups[groups.length - 1]
    if (last && last[0].target.since === row.target.since && last[0].target.until === row.target.until) last.push(row)
    else groups.push([row])
  }
  // 처음에는 가까운 일정만 보여 준다. 뒤쪽 모집을 골라 두었으면 거기까지는 펼친다
  const lastChosen = groups.reduce((last, group, index) => (group.some((row) => row.chosen) ? index : last), -1)
  const shown = all ? groups.length : Math.max(kept, lastChosen + 1)
  const toggle = (key: string) => {
    // 지금 일정에 있는 모집의 이름으로 다시 적는다: 날짜가 바뀐 모집은 새 이름으로 옮기고, 지나간 모집은 정리한다
    const picked = chosenTargets(targets, settings.chosen)
    const next = [...picked].filter((item) => item !== key)
    if (!picked.has(key)) next.push(key)
    // 누른 단추에 초점이 있었을 때만 돌려준다 (누를 때 단추에 초점을 주지 않는 브라우저에서 없던 초점이 생기지 않게)
    pressed.current = document.activeElement?.classList.contains('pyro-choose') ? key : null
    setKept(shown)
    update({ chosen: next.slice(-MAX_CHOSEN), plans: plansOf(next) })
  }
  /** 모집마다 정해 둔 뽑을 횟수 */
  const planned = plansByTarget(targets, settings.plans)
  /** 뽑을 횟수는 목표로 고른 모집 것만, 지금 일정의 이름으로 다시 적어 남긴다 */
  const plansOf = (keys: string[], change?: { key: string; value: GoalPlan | null }) => {
    const plans: Record<string, GoalPlan> = {}
    for (const target of targets) {
      if (!keys.includes(target.key)) continue
      const value = change?.key === target.key ? change.value : planned.get(target.key)
      if (value !== null && value !== undefined) plans[target.key] = value
    }
    return plans
  }
  /** 목표에서 뽑을 횟수를 정한다 (null이면 천장까지). 고른 모집도 지금 일정의 이름으로 같이 다시 적는다: 둘이 따로 놀지 않게 */
  const plan = (key: string, value: GoalPlan | null) => {
    const keys = [...chosenTargets(targets, settings.chosen)]
    update({ chosen: keys.slice(-MAX_CHOSEN), plans: plansOf(keys, { key, value }) })
  }

  return (
    <>
      <section className="card pyro" aria-labelledby="pyro-title">
        <div className="card-head">
          <h2 id="pyro-title">내 청휘석</h2>
        </div>
        <div className={balance ? 'pyro-top with-chart' : 'pyro-top'}>
        <div className="pyro-have">
          <div className="plan-fields">
            <NumberField label="지금 가진 청휘석" value={settings.pyroxene} max={MAX_PYROXENE} step={PYROXENE_PER_PULL} onChange={(pyroxene) => update({ pyroxene })} />
            <NumberField
              label="모집 티켓 (횟수)"
              note="10회 모집 티켓 1장은 10으로 적어요."
              value={settings.tickets}
              max={MAX_TICKETS}
              onChange={(tickets) => update({ tickets })}
            />
          </div>
          <p className="pyro-stacks">
            지금 스택{' '}
            <b>
              {STACK_LABEL.SPECIAL} {record.SPECIAL.current} · 일반 {record.NORMAL.current}
            </b>{' '}
            <a href={pageHash('bluearchive', 'luck')}>운 분석에서 고치기</a>
          </p>
        </div>
        {balance && (
          <div className="pyro-balance" role="group" aria-labelledby="pyro-balance-title">
            {/* 설명은 제목 옆에 둔다 (그래프가 차지하는 높이를 줄여 아래의 결과가 덜 밀리게) */}
            <p className="pyro-balance-head">
              <span className="field-label" id="pyro-balance-title">
                날짜별 청휘석
              </span>
              <span className="plan-note">
                {chosen.length > 0 ? '목표로 정한 모집이 끝나는 날에 그 목표에 쓰는 만큼 줄어요.' : '목표를 정하면 그 모집에 쓰는 만큼 줄어드는 것도 보여요.'}
              </span>
            </p>
            <BalanceChart series={balance} />
            <BalanceTable series={balance} />
          </div>
        )}
        </div>

        {/* 모으는 양은 한 줄로 접어 둔다: 결과(아래 모집 목록)가 먼저 보이게 */}
        <details className="pyro-earn">
          <summary>
            <span className="pyro-earn-title">모으는 양</span>
            <span className="pyro-earn-figure">
              한 달에 약 {count(monthly.pyroxene)}개{monthly.ticketPulls > 0 && ` + 티켓 ${monthly.ticketPulls}회`}
            </span>
            <span className="pyro-earn-open">고치기</span>
          </summary>

        <div className="pyro-income" role="group" aria-labelledby="pyro-income-title">
          <div className="pyro-income-head">
            <p className="field-label" id="pyro-income-title">
              모으는 청휘석
            </p>
            <button type="button" className="ghost small" onClick={() => update({ income: { ...DEFAULT_INCOME } })}>
              기본값으로
            </button>
          </div>
          <div className="pyro-income-grid">
            <IncomeField label="일일 임무" per="하루" value={income.daily} onChange={(daily) => earn({ daily })} />
            <IncomeField label="주간 임무" per="한 주" value={income.weekly} onChange={(weekly) => earn({ weekly })} />
            <IncomeField label="출석" per="10일" step={10} value={income.attendance} onChange={(attendance) => earn({ attendance })} />
            <IncomeField label="전술 대회" per="하루" value={income.arena} onChange={(arena) => earn({ arena })}>
              <span className="chip-row" role="group" aria-label="전술 대회 순위로 채우기">
                {ARENA_RANKS.map((rank) => (
                  <button key={rank.label} type="button" className="chip" aria-pressed={income.arena === rank.daily} onClick={() => earn({ arena: rank.daily })}>
                    {rank.label}
                    <span className="chip-count">{rank.daily}</span>
                  </button>
                ))}
              </span>
            </IncomeField>
            <IncomeField label="총력전" per="한 시즌" step={50} value={income.raid} onChange={(raid) => earn({ raid })}>
              <span className="chip-row" role="group" aria-label="총력전 등급으로 채우기">
                {RAID_TIERS.map((tier) => (
                  <button
                    key={tier.key}
                    type="button"
                    className="chip"
                    aria-pressed={income.raid === raidTotal(tier.rank)}
                    onClick={() => earn({ raid: raidTotal(tier.rank) })}
                  >
                    {tier.label}
                    <span className="chip-count">{count(raidTotal(tier.rank))}</span>
                  </button>
                ))}
              </span>
            </IncomeField>
            <IncomeField label="대결전" per="한 시즌" step={50} value={income.elim} onChange={(elim) => earn({ elim })}>
              <span className="chip-row" role="group" aria-label="대결전 순위 보상">
                <button type="button" className="chip" aria-pressed={income.elimTicket} onClick={() => earn({ elimTicket: !income.elimTicket })}>
                  10회 모집 티켓도 받아요
                </button>
              </span>
            </IncomeField>
            <IncomeField label="참가 임무" per="열린 날" value={income.join} onChange={(join) => earn({ join })} />
            <IncomeField label="이벤트" per="하나" step={10} value={income.event} onChange={(event) => earn({ event })} />
            <IncomeField label="점검 보상" per="한 번" step={10} value={income.maintenance} onChange={(maintenance) => earn({ maintenance })} />
            <IncomeField label="그 밖에" per="한 달" step={100} value={income.extra} onChange={(extra) => earn({ extra })} />
          </div>
          <details className="pyro-about">
            <summary>숫자는 이렇게 정했어요</summary>
            <ul>
              <li>꾸준히 받는 것만 세요. 메인 스토리, 임무, 업적처럼 한 번만 받는 것은 넣지 않았어요.</li>
              <li>
                <b>일일·주간 임무, 출석</b>: 다 했을 때 받는 수예요. 출석은 10일에 150개(5일째 50개, 10일째 100개)예요.
              </li>
              <li>
                <b>전술 대회</b>: 일일 보상이에요. 순위에 따라 달라서, 순위 단추를 누르거나 내가 받는 수를 적어 주세요.
              </li>
              <li>
                <b>총력전</b>: 순위 보상(플래티넘 1,200 · 골드 1,000 · 실버 800 · 브론즈 600)에 누적 점수 보상 {RAID_SCORE}개를 더한 값이에요.
              </li>
              <li>
                <b>대결전</b>: 누적 점수 보상 {RAID_SCORE}개예요. 순위 보상은 등급과 상관없이 10회 모집 티켓 1장이에요 (방어 타입마다 한 번 이상 깨야 받아요).
              </li>
              <li>
                <b>참가 임무</b>: 총력전이나 종합전술시험이 열린 날 한 번 참가하면 받는 일일 임무예요.
              </li>
              <li>
                <b>이벤트</b>: 스토리·퀘스트·챌린지 첫 클리어와 이벤트 임무를 더한 어림이에요. 이벤트마다 800~2,400개쯤으로 달라요. 챌린지를 다 못 깨면
                줄여 주세요. 복각 이벤트도 다시 받아요.
              </li>
              <li>
                <b>점검 보상</b>: 정기 점검 한 번에 받는 수예요. 점검 시간에 따라 360~600개로 달라요. 새 이벤트나 복각이 시작하는 날에 점검이 있다고 봐요.
              </li>
              <li>
                <b>그 밖에</b>: 쿠폰, 웹 이벤트, 기념 보상처럼 위에 없는 것을 한 달 치로 적어요.
              </li>
            </ul>
          </details>
        </div>

        <div className="pyro-packs" role="group" aria-labelledby="pyro-packs-title">
          <p className="field-label" id="pyro-packs-title">
            월간 패키지를 샀나요?
          </p>
          <div className="chip-row">
            {PACK_KINDS.map((kind) => (
              <button
                key={kind}
                type="button"
                className="chip"
                aria-pressed={settings.packs[kind]}
                onClick={() => update({ packs: { ...settings.packs, [kind]: !settings.packs[kind] } })}
              >
                {PACKS[kind].label}
                <span className="chip-count">+{count(packTotal(kind))}</span>
              </button>
            ))}
          </div>
          <p className="plan-note">
            기본은 안 산 것으로 계산해요. 샀으면 눌러 주세요. 30일마다 계속 산다고 보고 모으는 양에 더해요 (월간: 바로 {PACKS.monthly.instant}개 + 매일{' '}
            {PACKS.monthly.daily}개, 하프: 바로 {PACKS.half.instant}개 + 매일 {PACKS.half.daily}개). 살 때 바로 받은 것은 지금 가진 청휘석에 들어 있다고
            보고, 매일 받는 것과 다시 살 때 받는 것만 더해요.
          </p>
        </div>

        <dl className="stats pyro-summary">
          <div>
            <dt>한 달에 모으는 양</dt>
            <dd>
              약 {count(monthly.pyroxene)}개
              <span className="sub">
                모집 약 {Math.floor(monthly.pyroxene / PYROXENE_PER_PULL)}회
                {monthly.ticketPulls > 0 && ` + 티켓 ${monthly.ticketPulls}회`}
              </span>
            </dd>
          </div>
          <div>
            <dt>하루에</dt>
            <dd>약 {count(Math.round(monthly.pyroxene / 30))}개</dd>
          </div>
          <div>
            <dt>천장 한 번 ({HARD_PITY}스택)</dt>
            <dd>
              {count(ceilingCost)}개
              <span className="sub">
                {perDay > 0 ? `지금 모으는 양으로 약 ${Math.ceil(ceilingCost / perDay)}일${monthly.ticketPulls > 0 ? ' (티켓 포함)' : ''}` : '모으는 양을 적어 주세요'}
              </span>
            </dd>
          </div>
        </dl>
        <p className="hint">
          한 달 어림은 총력전·대결전을 한 달에 한 번쯤, 이벤트를 두 주에 한 번쯤으로 본 값이에요 (미래시 일정의 간격으로 계산해요). 아래 모집마다의
          계산은 어림이 아니라 일정의 날짜대로 더해요.
        </p>
        </details>
        <p className="hint">적은 값은 이 브라우저에만 저장하고 서버로 보내지 않아요.</p>
      </section>

      <section className="card pyro-targets" aria-labelledby="pyro-targets-title" ref={list}>
        <div className="card-head">
          <h2 id="pyro-targets-title">다가오는 픽업 모집</h2>
          {chosen.length > 0 && <span className="badge subtle">{chosen.length}개 뽑기로 함</span>}
        </div>
        {!schedule && !error && <p className="muted">일정을 불러오는 중이에요…</p>}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        {schedule && !schedule.checkedAt && <p className="muted">지금은 일정을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
        {schedule?.checkedAt && rows.length === 0 && <p className="muted">미래시에 다가오는 픽업 모집이 없어요.</p>}

        {chosen.length > 0 ? (
          <section className="pyro-goals" aria-labelledby="pyro-goals-title">
            <h3 id="pyro-goals-title">내 목표</h3>
            <ul>
              {chosen.map((row) => (
                <GoalItem
                  key={row.target.key}
                  row={row}
                  plan={planned.get(row.target.key)}
                  onPlan={(value) => plan(row.target.key, value)}
                  advice={row.short > 0 ? goalAdvice(targets, settings, record, now, times, row.target.key) : null}
                />
              ))}
            </ul>
          </section>
        ) : (
          rows.length > 0 && (
            <p className="hint pyro-goal-hint">
              꼭 뽑을 학생에 <b>뽑을게요</b>를 눌러 목표로 정하면, 그 전 모집에 몇 번까지 써도 되는지 알려 드려요.
            </p>
          )
        )}

        {groups.slice(0, shown).map((group) => {
          const first = group[0].target
          const status = first.started ? '진행 중' : first.confirmed ? '확정' : '예상'
          return (
            <section key={`${first.since}-${first.until}`} className="pyro-group" aria-label={whenLabel(first, now)}>
              <h3 className="pyro-when">
                <span className={first.confirmed || first.started ? 'future-status confirmed' : 'future-status'}>{status}</span>
                {whenLabel(first, now)}
                {first.free100 && <span> · 무료 100회 모집 기간</span>}
              </h3>
              <ol className="pyro-list">
                {bundles(group).map((bundle) => (
                  <BundleRow key={bundle[0].target.key} bundle={bundle} icons={icons} onToggle={toggle} />
                ))}
              </ol>
            </section>
          )
        })}

        {groups.length > shown && (
          <button type="button" className="ghost more" onClick={() => setAll(true)}>
            뒤 일정 더 보기 (모집 {groups.slice(shown).reduce((sum, group) => sum + group.length, 0)}개)
          </button>
        )}

        <p className="hint">
          <b>뽑을게요</b>를 누른 모집(목표)은 천장까지 간다고 보고(가장 나쁜 경우) 그만큼을 뒤의 모집에서 빼요. 실제로는 그 전에 나오는 일이 더
          많아서, <b>내 목표</b>에서 평균만큼이나 정한 횟수만 뽑기로 바꿀 수 있어요. 그 횟수를 다 뽑으면 픽업이 나온 것으로 보고 뒤의 스택을 0에서
          다시 세요. 스택은 한정 픽업과 일반 모집이 따로 이어지고, 모집 마일리지 보상의 10회 모집 티켓은 먼저 쓴다고 봐요.
        </p>
        <p className="hint">
          <b>나올 확률</b>은 그 횟수를 뽑는 동안 픽업 학생이 한 번이라도 나올 확률이에요: 1회에 0.7%, 100스택에서는 50%, 200스택에서는 확정으로
          계산해요. 같은 숫자인 학생들은 한 줄에 묶어 보여 줘요.
        </p>
        <p className="hint">
          목표 앞의 모집에는 목표를 지키면서 뽑을 수 있는 횟수를 알려 줘요: 그 모집 하나만 더 뽑을 때의 횟수라서, 여러 모집에 나눠 뽑으려면 하나를{' '}
          <b>뽑을게요</b>로 정한 뒤 다시 보세요. 같은 스택(한정끼리, 일반끼리)의 모집에서 뽑다가 픽업이 나오면 스택이 0으로 돌아가서 목표까지 더
          들어요. 그 경우까지 쳐서 계산해요. <b>예상</b> 일정은 날짜가 바뀔 수 있어요.
        </p>
        <p className="hint">
          청휘석은 그 모집이 끝나는 날까지 모이는 양이에요. 일일 임무·출석·전술 대회는 날수만큼, 주간 임무는 꽉 찬 주만큼 더해요. 총력전·대결전은
          미래시 일정에서 끝난 다음 날에, 이벤트와 점검 보상은 이벤트가 시작하는 날에, 참가 임무는 총력전·종합전술시험이 열린 날마다 더해요. 이미
          시작한 이벤트와, 지금 진행 중인 총력전·대결전의 누적 점수 보상은 받은 것으로 보고 더하지 않아요. 대결전의 10회 모집 티켓은 받은 뒤 50일
          안에 있는 모집에만 써요.
        </p>
      </section>
    </>
  )
}

/**
 * 한 기간의 모집을 줄로 묶는다: 숫자가 모두 같은 모집(같은 스택, 같은 상태)은 한 줄에 학생만 나란히 둔다.
 * 목표로 고른 모집은 뽑을 횟수가 저마다라 따로 둔다
 */
function bundles(group: PlanRow[]): PlanRow[][] {
  const same = (row: PlanRow) =>
    row.chosen
      ? row.target.key
      : [row.target.kind, row.available, row.cost, row.pulls, row.can, row.mileagePulls, row.ticketPulls, row.spare, row.guard, row.guardShort, row.guardSameStack].join('|')
  const found = new Map<string, PlanRow[]>()
  for (const row of group) {
    const key = same(row)
    const bundle = found.get(key)
    if (bundle) bundle.push(row)
    else found.set(key, [row])
  }
  return [...found.values()]
}

/** 패키지 묶음을 부르는 이름: "월간 청휘석 패키지를", "월간과 하프 월간 패키지를 둘 다" */
const packNames = (kinds: PackKind[]) => (kinds.length > 1 ? '월간과 하프 월간 패키지를 둘 다' : `${PACKS[kinds[0]].label}를`)

/** 목표의 판정: 뽑으려는 횟수(천장·평균·직접)를 다 뽑을 수 있는지 */
function goalVerdict(row: PlanRow): string {
  const toCeiling = row.want >= row.pulls
  if (row.short === 0) {
    return toCeiling
      ? `천장까지 갈 수 있어요 · ${count(row.after)}개 남아요`
      : `${row.want}회 뽑을 수 있어요 · 나올 확률 ${chanceText(row.chance)} · ${count(row.after)}개 남아요`
  }
  // 모자라는 양은 청휘석으로 말한다 (모집 횟수로 바꾸면 마일리지 보상 티켓으로 하는 몫 때문에 뽑을 수 있는 횟수와 셈이 안 맞아 보인다)
  const upTo = row.can > 0 ? `${row.want}회 가운데 ${row.can}회까지 뽑을 수 있어요 (나올 확률 ${chanceText(row.chance)})` : '아직 뽑을 수 없어요'
  return `${toCeiling ? '천장까지' : `${row.want}회에`} ${count(row.short)}개 모자라요 · ${upTo}`
}

interface GoalProps {
  row: PlanRow
  /** 정해 둔 뽑을 횟수 (없으면 천장까지) */
  plan: GoalPlan | undefined
  onPlan: (value: GoalPlan | null) => void
  advice: GoalAdvice | null
}

/** 목표 한 줄: 얼마나 뽑을지, 갈 수 있는지, 모자라면 어떻게 채울 수 있는지 */
function GoalItem({ row, plan, onPlan, advice }: GoalProps) {
  const id = useId()
  const { target } = row
  const stack = HARD_PITY - row.pulls
  const average = averagePulls(stack)
  /** 평균만큼 뽑을 때 나올 확률. 스택이 아주 높으면(183부터) 평균이 천장까지 남은 횟수와 같아서 확정이다 */
  const odds = pickupChance(stack, average)
  const mode = plan === undefined ? 'ceiling' : plan === 'average' ? 'average' : 'custom'
  const ways: string[] = []
  if (advice) {
    ways.push(advice.perDay === null ? '모집이 끝나기까지 더 모을 날이 없어요' : `하루 ${count(advice.perDay)}개씩 더 모으면 돼요`)
    if (advice.packs) {
      // 30일이 넘게 남았으면 그동안 다시 사는 것까지 친 것이다
      const buy = row.days > 30 ? '30일마다 계속 사면' : '지금 사면'
      ways.push(
        advice.packs.short === 0
          ? `${packNames(advice.packs.kinds)} ${buy} 갈 수 있어요`
          : `${advice.packs.kinds.length > 1 ? '패키지를 다' : packNames(advice.packs.kinds)} 사도 ${count(advice.packs.short)}개 모자라요`,
      )
    }
  }
  return (
    <li className={row.short === 0 ? 'pyro-goal enough' : 'pyro-goal short'}>
      <span className="pyro-goal-name">
        {target.student}
        <span className="sub"> {dayLabel(target.since)}{target.until ? ` ~ ${dayLabel(target.until)}` : ' ~'}</span>
      </span>
      <span className="pyro-goal-plan">
        <label className="visually-hidden" htmlFor={id}>
          {target.student}에서 뽑을 횟수
        </label>
        <select
          id={id}
          className="plan-select"
          value={mode}
          onChange={(event) => onPlan(event.target.value === 'ceiling' ? null : event.target.value === 'average' ? 'average' : Math.min(row.pulls, 100))}
        >
          <option value="ceiling">천장까지 ({row.pulls}회 · 확정)</option>
          <option value="average">{odds >= 1 ? `평균만큼 (${average}회 · 확정)` : `평균만큼 (약 ${average}회 · 확률 ${chanceText(odds)})`}</option>
          <option value="custom">횟수 정하기</option>
        </select>
        {typeof plan === 'number' && (
          <span className="pyro-goal-count">
            <NumberInput id={`${id}-count`} label={`${target.student}에서 뽑을 횟수 (회)`} value={row.want} min={1} max={row.pulls} onChange={onPlan} />
            <span aria-hidden="true">회</span>
          </span>
        )}
      </span>
      <span className="pyro-goal-verdict">
        <span aria-hidden="true">{row.short === 0 ? '✓' : '△'}</span> {goalVerdict(row)}
      </span>
      {ways.length > 0 && <span className="pyro-goal-ways">{ways.join(' · ')}</span>}
    </li>
  )
}

/** 고르지 않은 모집의 판정: 뒤에 목표가 없으면 가진 것으로, 있으면 그 목표를 지키면서 뽑을 수 있는 횟수(spare)로 */
function freeVerdict(row: PlanRow): { enough: boolean; share: number; text: string } {
  if (row.spare === null) {
    if (row.short === 0) return { enough: true, share: 1, text: `천장까지 갈 수 있어요 · ${count(row.after)}개 남아요` }
    return {
      enough: false,
      share: row.cost > 0 ? Math.min(1, row.available / row.cost) : 1,
      text:
        row.can > 0
          ? `${row.can}회 뽑을 수 있어요 · 나올 확률 ${chanceText(row.chance)} · 천장까지 ${row.pulls - row.can}회 모자라요`
          : `아직 뽑을 수 없어요 · 천장까지 ${row.pulls}회 모자라요`,
    }
  }
  const enough = row.spare >= row.pulls
  return {
    enough,
    share: Math.min(1, row.spare / row.pulls),
    text: enough
      ? `목표(${row.guard})를 지키면서 천장까지 갈 수 있어요`
      : row.spare > 0
        ? `목표(${row.guard})를 지키려면 여기서는 ${count(row.spare)}회까지 뽑을 수 있어요 · 나올 확률 ${chanceText(row.chance)}`
        : row.guardShort
          ? `목표(${row.guard})가 이미 모자라요. 여기서 뽑으면 더 모자라요`
          : `여기서 뽑으면 목표(${row.guard})가 모자라요`,
  }
}

interface BundleProps {
  /** 숫자가 같은 모집들 (목표는 하나씩) */
  bundle: PlanRow[]
  icons: ReturnType<typeof useIconIndex>
  onToggle: (key: string) => void
}

/** 모집 한 줄: 학생(들)과 고르는 단추 | 청휘석 막대와 판정 */
function BundleRow({ bundle, icons, onToggle }: BundleProps) {
  const row = bundle[0]
  const { target } = row
  const free = row.mileagePulls + row.ticketPulls
  /** 모이는 청휘석에 들어간 일정 수: "총력전 1번 · 이벤트 2개" */
  const seasons = [
    row.counted.raids > 0 && `총력전 ${row.counted.raids}번`,
    row.counted.elims > 0 && `대결전 ${row.counted.elims}번`,
    row.counted.events > 0 && `이벤트 ${row.counted.events}개`,
  ].filter((part): part is string => Boolean(part))
  const verdict = row.chosen
    ? { enough: row.short === 0, share: row.cost > 0 ? Math.min(1, row.available / row.cost) : 1, text: goalVerdict(row) }
    : freeVerdict(row)
  return (
    <li className={row.chosen ? 'pyro-row chosen' : 'pyro-row'}>
      <ul className="pyro-students">
        {bundle.map((each) => (
          <li key={each.target.key} className="pyro-student">
            <ItemIcon src={studentIcon(icons, each.target.studentId, each.target.student)} name={each.target.student} rarity="top" />
            <span className="student-text">
              <span className="student-name">{each.target.student}</span>
              <span className={`recruit-type ${each.target.type}`}>{recruitmentLabel(each.target)}</span>
            </span>
            <button type="button" className="chip pyro-choose" data-target={each.target.key} aria-pressed={each.chosen} onClick={() => onToggle(each.target.key)}>
              {each.chosen ? '뽑기로 했어요' : '뽑을게요'}
              <span className="visually-hidden"> ({each.target.student})</span>
            </button>
          </li>
        ))}
      </ul>
      <div className={verdict.enough ? 'pyro-meter enough' : 'pyro-meter short'}>
        <div className="meter" aria-hidden="true">
          <div className="meter-fill" style={{ width: `${verdict.share * 100}%` }} />
        </div>
        <p className="pyro-verdict">
          <span aria-hidden="true">{verdict.enough ? '✓' : '△'}</span> {verdict.text}
        </p>
        <p className="pyro-numbers">
          모이는 청휘석 {count(row.available)}개 / {row.want >= row.pulls ? '천장까지' : `${row.want}회에`} {count(row.cost)}개
          <span className="sub">
            {' '}
            ({STACK_LABEL[target.kind]} {HARD_PITY - row.pulls}스택에서 모집 {row.want}회
            {free > 0 && `, 그중 티켓 ${free}회`})
          </span>
        </p>
        {seasons.length > 0 && <p className="pyro-counted">그때까지 {seasons.join(' · ')}</p>}
        {row.spare !== null && !row.guardShort && !verdict.enough && row.guardSameStack && (
          <p className="pyro-counted">목표와 같은 스택이라, 여기서 픽업이 나와 스택이 0으로 돌아가는 경우까지 쳤어요.</p>
        )}
      </div>
    </li>
  )
}
