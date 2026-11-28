import { useEffect, useId, useState, type ReactNode } from 'react'
import { fetchFutures } from '../api'
import { dayLabel, daysFromToday, HARD_PITY, loadRecord, paidPulls, PYROXENE_PER_PULL, recruitmentLabel, STACK_LABEL, studentIcon } from '../bluearchive'
import { useIconIndex } from '../icons'
import {
  chosenTargets,
  DEFAULT_INCOME,
  incomeTimes,
  loadSettings,
  MAX_CHOSEN,
  MAX_INCOME,
  MAX_PYROXENE,
  MAX_TICKETS,
  monthlyEstimate,
  PACKS,
  packTotal,
  planRows,
  planTargets,
  RAID_SCORE,
  RAID_TIERS,
  raidTotal,
  saveSettings,
  type Income,
  type PackKind,
  type PlanRow,
  type PlanSettings,
  type PlanTarget,
} from '../pyroxenePlan'
import type { FutureSchedule } from '../types'
import { ItemIcon } from './ItemIcon'
import { pageHash } from './Navigation'

const PACK_KINDS = Object.keys(PACKS) as PackKind[]
/** 처음에 보여 주는 기간 묶음 수 (나머지는 "더 보기") */
const FIRST_GROUPS = 4
const count = (value: number) => value.toLocaleString()

const clamp = (text: string, max: number) => {
  const parsed = Math.round(Number(text))
  return Number.isFinite(parsed) ? Math.min(max, Math.max(0, parsed)) : 0
}

interface InputProps {
  id: string
  describedBy?: string
  value: number
  max: number
  step?: number
  onChange: (value: number) => void
}

/** 숫자 칸: 비워 둘 수 있고(0으로 본다), 범위를 넘으면 범위 안으로 */
function NumberInput({ id, describedBy, value, max, step, onChange }: InputProps) {
  const [text, setText] = useState(value === 0 ? '' : String(value))
  const [seen, setSeen] = useState(value)
  // 단추로 값이 바뀌면(총력전 등급, 기본값으로) 칸도 그 값으로 채운다. 내가 치는 중인 글은 건드리지 않는다
  if (seen !== value) {
    setSeen(value)
    if (clamp(text, max) !== value) setText(value === 0 ? '' : String(value))
  }
  return (
    <input
      id={id}
      className="text-input number-input"
      type="number"
      inputMode="numeric"
      min={0}
      max={max}
      step={step}
      placeholder="0"
      value={text}
      aria-describedby={describedBy}
      onChange={(event) => {
        setText(event.target.value)
        onChange(clamp(event.target.value, max))
      }}
      onBlur={() => setText(value === 0 ? '' : String(value))}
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

interface IncomeRowProps extends Omit<InputProps, 'id' | 'describedBy' | 'max'> {
  label: string
  /** "하루에", "한 시즌에" */
  per: string
  note: ReactNode
  children?: ReactNode
}

/** 수입 한 줄: 이름 | 숫자 칸과 단위 | 설명 (과 단추) */
function IncomeRow({ label, per, note, children, ...input }: IncomeRowProps) {
  const id = useId()
  return (
    <div className="pyro-income-row">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <span className="pyro-income-amount">
        <NumberInput id={id} describedBy={`${id}-note`} max={MAX_INCOME} {...input} />
        <span className="pyro-income-per">개 / {per}</span>
      </span>
      <div className="pyro-income-about">
        <span className="plan-note" id={`${id}-note`}>
          {note}
        </span>
        {children}
      </div>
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
  const icons = useIconIndex('bluearchive', true)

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
  // 같은 기간(시작·끝이 같은 모집)끼리 묶는다
  const groups: PlanRow[][] = []
  for (const row of rows) {
    const last = groups[groups.length - 1]
    if (last && last[0].target.since === row.target.since && last[0].target.until === row.target.until) last.push(row)
    else groups.push([row])
  }
  // 처음에는 가까운 일정만 보여 준다. 뒤쪽 모집을 골라 두었으면 거기까지는 펼친다
  const lastChosen = groups.reduce((last, group, index) => (group.some((row) => row.chosen) ? index : last), -1)
  const shown = all ? groups.length : Math.max(FIRST_GROUPS, lastChosen + 1)
  const toggle = (key: string) => {
    // 지금 일정에 있는 모집의 이름으로 다시 적는다: 날짜가 바뀐 모집은 새 이름으로 옮기고, 지나간 모집은 정리한다
    const picked = chosenTargets(targets, settings.chosen)
    const next = [...picked].filter((item) => item !== key)
    if (!picked.has(key)) next.push(key)
    update({ chosen: next.slice(-MAX_CHOSEN) })
  }

  return (
    <>
      <section className="card pyro" aria-labelledby="pyro-title">
        <div className="card-head">
          <h2 id="pyro-title">내 청휘석과 모으는 양</h2>
        </div>
        <p className="hint">적은 값은 이 브라우저에만 저장하고 서버로 보내지 않아요.</p>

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

        <div className="pyro-income" role="group" aria-labelledby="pyro-income-title">
          <div className="pyro-income-head">
            <p className="field-label" id="pyro-income-title">
              모으는 청휘석
            </p>
            <button type="button" className="ghost small" onClick={() => update({ income: { ...DEFAULT_INCOME } })}>
              기본값으로
            </button>
          </div>
          <p className="plan-note">
            꾸준히 받는 것만 세요. 메인 스토리와 임무처럼 한 번만 받는 것은 넣지 않았어요. 순위에 따라 다른 값은 내 것에 맞게 고쳐 주세요.
          </p>
          <IncomeRow label="일일 임무" per="하루" note="일일 임무를 다 했을 때예요." value={income.daily} onChange={(daily) => earn({ daily })} />
          <IncomeRow label="주간 임무" per="한 주" note="주간 임무를 다 했을 때예요." value={income.weekly} onChange={(weekly) => earn({ weekly })} />
          <IncomeRow
            label="전술 대회"
            per="하루"
            note="일일 보상이에요. 순위에 따라 달라요 (1위 45개, 3~10위 35개, 11~100위 30개). 내가 받는 수를 적어 주세요."
            value={income.arena}
            onChange={(arena) => earn({ arena })}
          />
          <IncomeRow
            label="총력전"
            per="한 시즌"
            note={`순위 보상에 누적 점수 보상 ${RAID_SCORE}개를 더한 값이에요. 등급을 누르면 채워져요.`}
            value={income.raid}
            step={50}
            onChange={(raid) => earn({ raid })}
          >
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
          </IncomeRow>
          <IncomeRow
            label="대결전"
            per="한 시즌"
            note="누적 점수 보상이에요. 순위 보상은 등급과 상관없이 10회 모집 티켓 1장이에요 (방어 타입마다 한 번 이상 깨야 받아요)."
            value={income.elim}
            step={50}
            onChange={(elim) => earn({ elim })}
          >
            <span className="chip-row" role="group" aria-label="대결전 순위 보상">
              <button type="button" className="chip" aria-pressed={income.elimTicket} onClick={() => earn({ elimTicket: !income.elimTicket })}>
                10회 모집 티켓도 받아요
              </button>
            </span>
          </IncomeRow>
          <IncomeRow
            label="이벤트"
            per="하나"
            note="스테이지 첫 클리어와 3성 보상이에요 (퀘스트 360개 + 챌린지 180개). 복각 이벤트도 다시 받아요."
            value={income.event}
            step={10}
            onChange={(event) => earn({ event })}
          />
          <IncomeRow
            label="그 밖에"
            per="한 달"
            note="출석, 점검 보상, 쿠폰처럼 위에 없는 것을 더하고 싶을 때 적어요."
            value={income.extra}
            step={100}
            onChange={(extra) => earn({ extra })}
          />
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
            {PACKS.monthly.daily}개, 하프: 바로 {PACKS.half.instant}개 + 매일 {PACKS.half.daily}개).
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
          <div>
            <dt>지금 스택</dt>
            <dd className="text">
              {STACK_LABEL.SPECIAL} {record.SPECIAL.current} · 일반 {record.NORMAL.current}
              <span className="sub">
                <a href={pageHash('bluearchive', 'luck')}>운 분석에서 고치기</a>
              </span>
            </dd>
          </div>
        </dl>
        <p className="hint">
          한 달 어림은 총력전·대결전을 한 달에 한 번쯤, 이벤트를 두 주에 한 번쯤으로 본 값이에요 (미래시 일정의 간격으로 계산해요). 아래 모집마다의
          계산은 어림이 아니라 일정의 날짜대로 더해요.
        </p>
      </section>

      <section className="card pyro-targets" aria-labelledby="pyro-targets-title">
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
                {group.map((row) => (
                  <TargetRow key={row.target.key} row={row} icon={studentIcon(icons, row.target.studentId, row.target.student)} onToggle={() => toggle(row.target.key)} />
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
          <b>뽑을게요</b>를 누른 모집은 천장까지 간다고 보고(가장 나쁜 경우) 그만큼을 뒤의 모집에서 빼요. 실제로는 그 전에 나오는 일이 더 많아요.
          스택은 한정 픽업과 일반 모집이 따로 이어지고, 모집 마일리지 보상의 10회 모집 티켓은 먼저 쓴다고 봐요. <b>예상</b> 일정은 날짜가 바뀔 수
          있어요.
        </p>
        <p className="hint">
          청휘석은 그 모집이 끝나는 날까지 모이는 양이에요. 일일 임무와 전술 대회는 날수만큼, 주간 임무는 꽉 찬 주만큼 더해요. 총력전·대결전은 미래시
          일정에서 끝난 다음 날에, 이벤트는 시작하는 날에 더해요. 이미 시작한 이벤트와, 지금 진행 중인 총력전·대결전의 누적 점수 보상은 받은 것으로
          보고 더하지 않아요. 대결전의 10회 모집 티켓은 받은 뒤 50일 안에 있는 모집에만 써요.
        </p>
      </section>
    </>
  )
}

function TargetRow({ row, icon, onToggle }: { row: PlanRow; icon: string | null; onToggle: () => void }) {
  const { target } = row
  const enough = row.short === 0
  const share = row.cost > 0 ? Math.min(1, row.available / row.cost) : 1
  const free = row.mileagePulls + row.ticketPulls
  /** 모이는 청휘석에 들어간 일정 수: "총력전 1번 · 이벤트 2개" */
  const seasons = [
    row.counted.raids > 0 && `총력전 ${row.counted.raids}번`,
    row.counted.elims > 0 && `대결전 ${row.counted.elims}번`,
    row.counted.events > 0 && `이벤트 ${row.counted.events}개`,
  ].filter((part): part is string => Boolean(part))
  return (
    <li className={row.chosen ? 'pyro-row chosen' : 'pyro-row'}>
      <div className="pyro-student">
        <ItemIcon src={icon} name={target.student} rarity="top" />
        <span className="student-text">
          <span className="student-name">{target.student}</span>
          <span className={`recruit-type ${target.type}`}>{recruitmentLabel(target)}</span>
        </span>
      </div>
      <div className={enough ? 'pyro-meter enough' : 'pyro-meter short'}>
        <div className="meter" aria-hidden="true">
          <div className="meter-fill" style={{ width: `${share * 100}%` }} />
        </div>
        <p className="pyro-verdict">
          <span aria-hidden="true">{enough ? '✓' : '△'}</span>{' '}
          {enough
            ? `천장까지 갈 수 있어요 · ${count(row.after)}개 남아요`
            : `천장까지 ${count(row.short)}개(모집 ${Math.ceil(row.short / PYROXENE_PER_PULL)}회) 모자라요`}
        </p>
        <p className="pyro-numbers">
          모이는 청휘석 {count(row.available)}개 / 천장까지 {count(row.cost)}개
          <span className="sub">
            {' '}
            ({STACK_LABEL[target.kind]} {HARD_PITY - row.pulls}스택에서 모집 {row.pulls}회
            {free > 0 && `, 그중 티켓 ${free}회`})
          </span>
        </p>
        {seasons.length > 0 && <p className="pyro-counted">그때까지 {seasons.join(' · ')}</p>}
      </div>
      <button type="button" className="chip pyro-choose" aria-pressed={row.chosen} onClick={onToggle}>
        {row.chosen ? '뽑기로 했어요' : '뽑을게요'}
        <span className="visually-hidden"> ({target.student})</span>
      </button>
    </li>
  )
}
