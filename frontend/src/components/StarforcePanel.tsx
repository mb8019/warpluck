import { useDeferredValue, useEffect, useId, useMemo, useRef, useState } from 'react'
import {
  calculate,
  DESTROY_FROM,
  GUARD_STARS,
  loadPlan,
  MAX_LEVEL,
  MAX_MESO,
  maxStar,
  meso,
  MIN_LEVEL,
  MVP_GRADES,
  savePlan,
  sparesFor,
  tidy,
  type Mvp,
  type Plan,
  type Restore,
} from '../starforce'

/** 자주 쓰는 장비 레벨 */
const LEVELS = [130, 140, 150, 160, 200, 250]

/** 확률 글: 0과 100에 붙은 값은 "미만·이상"으로 (0.0%, 100.0%처럼 보이지 않게) */
const pct = (chance: number) =>
  chance >= 1 ? '100%' : chance >= 0.999 ? '99.9% 이상' : chance <= 0 ? '0%' : chance < 0.001 ? '0.1% 미만' : `${(chance * 100).toFixed(1)}%`

/** 표의 확률: 공지에 찍힌 자리까지 (31.5%, 2.055%처럼) */
const exact = (chance: number) => (chance === 0 ? '-' : `${+(chance * 100).toFixed(3)}%`)

/** 횟수 글: 큰 값은 정수, 작은 값은 소수 한 자리, 1 아래는 두 자리. 0이 아닌데 0으로 보이지 않게 한다 */
const times = (count: number) => {
  if (!Number.isFinite(count)) return '아주 많음'
  if (count >= 100) return Math.round(count).toLocaleString('ko-KR')
  if (count >= 1 || count === 0) return (+count.toFixed(1)).toLocaleString('ko-KR')
  return count < 0.01 ? '0.01 미만' : String(+count.toFixed(2))
}

/** 어림한 값(운에 따른 범위)은 앞의 세 자리까지만 적는다: 흉내 낸 횟수로는 그 아래 자리가 뜻이 없다 */
const rough = (value: number) => {
  if (value < 1000) return value
  const unit = 10 ** (Math.floor(Math.log10(value)) - 2)
  return Math.round(value / unit) * unit
}

/** 칸에 적은 글에서 숫자만 남긴다 (쉼표를 넣어 적어도 되게) */
const digits = (text: string, max: number) => {
  const value = Number(text.replace(/[^0-9]/g, ''))
  return Number.isFinite(value) ? Math.min(max, value) : 0
}

interface MesoFieldProps {
  id: string
  label: string
  note: string
  value: number
  onChange: (value: number) => void
}

/**
 * 메소를 적는 칸: 숫자만 받고, 아래에 "12억 3,456만"처럼 읽기 쉽게 다시 보여 준다.
 * 고치기 시작하면 적은 그대로 두고(쉼표를 다시 끼워 넣으면 커서가 끝으로 튄다) 칸을 떠나면 쉼표를 넣는다.
 * 칸에 들어올 때는 글을 바꾸지 않는다: 바꾸면 탭으로 들어와 전체가 선택된 것이 풀려서, 새로 적은 숫자가 뒤에 붙는다
 */
function MesoField({ id, label, note, value, onChange }: MesoFieldProps) {
  /** 적는 중인 글 (칸 안에 있을 때만) */
  const [typing, setTyping] = useState<string | null>(null)
  return (
    <div className="plan-field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        className="text-input number-input meso-field"
        type="text"
        inputMode="numeric"
        autoComplete="off"
        placeholder="0"
        value={typing ?? (value === 0 ? '' : value.toLocaleString('ko-KR'))}
        aria-describedby={`${id}-note`}
        onChange={(event) => {
          const next = digits(event.target.value, MAX_MESO)
          // 한도를 넘겨 적으면 적힌 수도 한도로 바꾼다 (보이는 수와 계산에 쓰는 수가 달라지지 않게)
          setTyping(next === MAX_MESO && event.target.value.replace(/[^0-9]/g, '').length > String(MAX_MESO).length ? String(MAX_MESO) : event.target.value)
          onChange(next)
        }}
        onBlur={() => setTyping(null)}
      />
      <span className="plan-note" id={`${id}-note`}>
        {value > 0 ? `${meso(value)} 메소 · ` : ''}
        {note}
      </span>
    </div>
  )
}

/**
 * 메이플스토리 스타포스 계산기: 장비 레벨과 지금 별·목표 별로 평균 메소, 파괴 없이 갈 확률, 별마다 드는 양을 본다.
 * 계산은 브라우저 안에서만 하고(서버로 보내지 않는다) 적은 칸은 이 브라우저에 남긴다
 */
export function StarforcePanel() {
  /**
   * 적은 그대로의 값. 화면과 계산에는 규칙 안으로 맞춘 plan을 쓴다. 둘을 나눠 두는 까닭: 레벨을 손으로 고쳐 적는 동안
   * 지나가는 값(200을 적다 보면 20)이 별을 깎아도, 다 적으면 고르던 별로 돌아오게 하려는 것이다
   */
  const [wanted, setWanted] = useState<Plan>(loadPlan)
  const plan = useMemo(() => tidy(wanted), [wanted])
  /** 레벨 칸에 적는 중인 글 */
  const [levelText, setLevelText] = useState(() => String(plan.level))
  const id = useId()

  // 고친 뒤에만 저장한다 (열기만 한 사람의 브라우저에는 아무것도 남기지 않는다)
  const touched = useRef(false)
  useEffect(() => {
    if (touched.current) savePlan(plan)
  }, [plan])

  // 계산(범위 어림 포함)은 조금 걸릴 수 있어서 칸은 바로 바뀌고 결과는 한 박자 뒤에 따라온다
  const settled = useDeferredValue(plan)
  const result = useMemo(() => calculate(settled), [settled])
  const stale = settled !== plan

  /** 칸을 고친다. 레벨 말고 다른 칸을 고치면 지금 보이는 값(규칙 안으로 맞춘 값)에서 이어 간다 */
  const change = (patch: Partial<Plan>) => {
    touched.current = true
    setWanted((current) => ({ ...tidy(current), ...patch }))
  }
  const setLevel = (level: number, text = String(level)) => {
    touched.current = true
    setLevelText(text)
    setWanted((current) => ({ ...current, level }))
  }

  const top = maxStar(plan.level)
  /** 이 계획에서 파괴될 수 있는지 (15성 이상에서 강화하는지) */
  const risky = plan.to > DESTROY_FROM
  /**
   * 파괴 방지가 걸리는 강화(15·16·17성에서 하는 강화)가 계획에 들어 있는지. 18성 위에서 시작해도, 터지면 12성부터 다시 올라오는
   * 복구 방법이면 그 별들을 다시 지난다
   */
  const guardable = plan.to > GUARD_STARS[0] && (plan.from <= GUARD_STARS[GUARD_STARS.length - 1] || plan.restore === 'plain')
  /** 이 계획에서 실제로 터질 수 있는지 (파괴 방지나 100% 성공으로 다 막았으면 false) */
  const breakable = result.destroys > 0
  const cap = maxStar(result.plan.level)
  const shown = result.rows.filter((row) => result.visits[row.star] > 1e-12)
  const largest = Math.max(1, ...shown.map((row) => result.visits[row.star] * (row.cost + row.destroy * row.destroyCost)))
  const beyond = Math.max(0, 1 - result.destroyCounts.slice(0, 3).reduce((sum, chance) => sum + chance, 0))

  return (
    <div className="plan starforce">
      <section className="card plan-form" aria-labelledby={`${id}-form`}>
        <div className="card-head">
          <h2 id={`${id}-form`}>장비와 목표</h2>
        </div>

        <div className="plan-field">
          <label className="field-label" htmlFor={`${id}-level`}>
            장비 레벨
          </label>
          <div className="chip-row">
            {LEVELS.map((level) => (
              <button key={level} type="button" className="chip" aria-label={`${level}레벨`} aria-pressed={plan.level === level} onClick={() => setLevel(level)}>
                {level}
              </button>
            ))}
            <input
              id={`${id}-level`}
              className="text-input number-input starforce-level"
              type="number"
              inputMode="numeric"
              min={MIN_LEVEL}
              max={MAX_LEVEL}
              value={levelText}
              aria-describedby={`${id}-level-note`}
              onChange={(event) => {
                const level = Math.round(Number(event.target.value))
                // 범위 안의 값일 때만 계산에 넣는다. 범위 밖이면 글만 바꿔 둔다 (떠날 때 마지막으로 쓴 값으로 돌아온다)
                if (event.target.value !== '' && Number.isFinite(level) && level >= MIN_LEVEL && level <= MAX_LEVEL) setLevel(level, event.target.value)
                else setLevelText(event.target.value)
              }}
              onBlur={() => setLevelText(String(plan.level))}
            />
          </div>
          <span className="plan-note" id={`${id}-level-note`}>
            {plan.level}레벨 장비는 {top}성까지 올릴 수 있어요. 비용은 레벨의 십의 자리까지만 봐요 ({Math.floor(plan.level / 10) * 10}레벨로 계산).
          </span>
        </div>

        <div className="plan-fields">
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-from`}>
              지금 별
            </label>
            <select id={`${id}-from`} className="plan-select" value={plan.from} onChange={(event) => change({ from: Number(event.target.value), to: Math.max(plan.to, Number(event.target.value) + 1) })}>
              {Array.from({ length: top }, (_, star) => (
                <option key={star} value={star}>
                  {star}성
                </option>
              ))}
            </select>
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-to`}>
              목표 별
            </label>
            <select id={`${id}-to`} className="plan-select" value={plan.to} onChange={(event) => change({ to: Number(event.target.value) })}>
              {Array.from({ length: top - plan.from }, (_, index) => plan.from + 1 + index).map((star) => (
                <option key={star} value={star}>
                  {star}성
                </option>
              ))}
            </select>
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-mvp`}>
              MVP 등급
            </label>
            <select id={`${id}-mvp`} className="plan-select" value={plan.mvp} onChange={(event) => change({ mvp: event.target.value as Mvp })}>
              {MVP_GRADES.map((grade) => (
                <option key={grade.key} value={grade.key}>
                  {grade.label}
                </option>
              ))}
            </select>
          </div>
        </div>

        <label className="checkbox">
          <input type="checkbox" checked={plan.pcRoom} onChange={(event) => change({ pcRoom: event.target.checked })} />
          <span>
            프리미엄 PC방에서 해요 (5% 할인)
            <span className="checkbox-note">MVP와 PC방 할인은 17성까지만 받고, 둘을 함께 받을 수 있어요.</span>
          </span>
        </label>
        <label className="checkbox">
          <input type="checkbox" checked={plan.guard} disabled={!guardable} onChange={(event) => change({ guard: event.target.checked })} />
          <span>
            파괴 방지를 켜요 (15·16·17성에서 강화할 때)
            <span className="checkbox-note">
              {guardable ? '그 별에서는 강화할 때마다 기본 비용의 2배가 더 들고, 실패해도 장비가 터지지 않아요.' : '15·16·17성에서 강화하는 계획일 때만 쓸 수 있어요.'}
            </span>
          </span>
        </label>

        <fieldset className="starforce-events">
          <legend className="field-label">썬데이 메이플 (그 주에 있는 것만 골라 주세요)</legend>
          <label className="checkbox">
            <input type="checkbox" checked={plan.sale} onChange={(event) => change({ sale: event.target.checked })} />
            <span>강화 비용 30% 할인</span>
          </label>
          <label className="checkbox">
            <input type="checkbox" checked={plan.sure} onChange={(event) => change({ sure: event.target.checked })} />
            <span>5·10·15성에서 강화하면 100% 성공</span>
          </label>
          <label className="checkbox">
            <input type="checkbox" checked={plan.twice} onChange={(event) => change({ twice: event.target.checked })} />
            <span>10성 이하에서 성공하면 두 단계 (1+1)</span>
          </label>
          <label className="checkbox">
            <input type="checkbox" checked={plan.gentle} onChange={(event) => change({ gentle: event.target.checked })} />
            <span>21성 이하에서 파괴 확률 30% 감소</span>
          </label>
        </fieldset>

        {risky && (
          <>
            <div className="plan-field" role="group" aria-labelledby={`${id}-restore`}>
              <span className="field-label" id={`${id}-restore`}>
                장비가 터지면
              </span>
              <div className="chip-row">
                {(
                  [
                    ['plain', '같은 장비 1개로 12성부터 다시'],
                    ['full', '터지기 전 별로 복구 (22성까지)'],
                  ] as [Restore, string][]
                ).map(([key, label]) => (
                  <button key={key} type="button" className="chip" aria-pressed={plan.restore === key} onClick={() => change({ restore: key })}>
                    {label}
                  </button>
                ))}
              </div>
              <span className="plan-note">
                {plan.restore === 'plain'
                  ? '흔적에 같은 장비 하나를 써서 12성으로 되살리는 방법이에요.'
                  : `같은 장비가 더 많이 들어요 (18성까지 1개, 19~20성 2개, 21성 3개, 22성부터 ${sparesFor(22)}개). 메소도 드는데 공식 글에 값이 없어서 직접 적어 주세요.`}
              </span>
            </div>
            <div className="plan-fields">
              <MesoField id={`${id}-spare`} label="같은 장비 1개 값 (메소)" note="터졌을 때 새로 구하는 값이에요. 비워 두면 0으로 봐요." value={plan.spare} onChange={(spare) => change({ spare })} />
              {plan.restore === 'full' && (
                <MesoField id={`${id}-fee`} label="복구 메소 (한 번에)" note="게임의 흔적 복구 창에 나오는 메소예요." value={plan.fee} onChange={(fee) => change({ fee })} />
              )}
            </div>
          </>
        )}
      </section>

      <section className="card plan-result" aria-labelledby={`${id}-result`} data-loading={stale || undefined}>
        <div className="card-head">
          <h2 id={`${id}-result`}>결과</h2>
          <span className="badge subtle">
            {result.plan.level}레벨 · {result.plan.from}성 → {result.plan.to}성
          </span>
        </div>
        <p className="plan-hero" aria-live="polite">
          <span className="plan-hero-label">평균으로 드는 메소</span>
          <strong className="plan-hero-value">{meso(result.cost)}</strong>
        </p>
        <dl className="stats">
          <div>
            <dt>평균 강화 횟수</dt>
            <dd>{times(result.attempts)}회</dd>
          </div>
          {result.plan.to > DESTROY_FROM && (
            <>
              <div>
                <dt>한 번도 안 터질 확률</dt>
                <dd>{pct(result.safe)}</dd>
              </div>
              <div>
                <dt>평균 파괴 횟수</dt>
                <dd>{times(result.destroys)}번</dd>
              </div>
            </>
          )}
          {result.recovery > 0 && (
            <div>
              <dt>그중 복구에 드는 메소</dt>
              <dd>{meso(result.recovery)}</dd>
            </div>
          )}
        </dl>

        {!result.spread ? (
          <p className="hint">평균 강화 횟수가 너무 많아서 운에 따른 범위는 계산하지 않았어요.</p>
        ) : result.spread.lucky < result.spread.unlucky ? (
          <table className="cost-table starforce-spread">
            <caption>운에 따라 이만큼 달라져요 (어림)</caption>
            <tbody>
              <tr>
                <th scope="row">
                  운이 좋으면<span className="sub">10번 중 1번</span>
                </th>
                <td className="cost-value">약 {meso(rough(result.spread.lucky))} 이하</td>
              </tr>
              <tr>
                <th scope="row">
                  절반은<span className="sub">2번 중 1번</span>
                </th>
                <td className="cost-value">약 {meso(rough(result.spread.median))} 이하</td>
              </tr>
              <tr>
                <th scope="row">
                  운이 나쁘면<span className="sub">10번 중 1번</span>
                </th>
                <td className="cost-value">약 {meso(rough(result.spread.unlucky))} 이상</td>
              </tr>
            </tbody>
          </table>
        ) : (
          <p className="hint">이 구간은 운에 따른 차이가 거의 없어요.</p>
        )}

        {breakable && (
          <table className="cost-table starforce-counts">
            <caption>목표까지 장비가 터지는 횟수</caption>
            <thead>
              <tr>
                <th scope="col">0번</th>
                <th scope="col">1번</th>
                <th scope="col">2번</th>
                <th scope="col">3번 이상</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>{pct(result.destroyCounts[0])}</td>
                <td>{pct(result.destroyCounts[1] ?? 0)}</td>
                <td>{pct(result.destroyCounts[2] ?? 0)}</td>
                <td>{pct(beyond)}</td>
              </tr>
            </tbody>
          </table>
        )}
        {breakable && result.plan.spare === 0 && (
          <p className="hint">터졌을 때 새 장비를 구하는 값은 0으로 계산했어요. 위에서 장비 값을 적으면 평균에 들어가요.</p>
        )}
      </section>

      <section className="card starforce-steps" aria-labelledby={`${id}-steps`} data-loading={stale || undefined}>
        <div className="card-head">
          <h2 id={`${id}-steps`}>별마다</h2>
        </div>
        <div className="starforce-scroll" tabIndex={0} role="region" aria-label="별마다의 표 (옆으로 밀어서 봐요)">
          <table className="cost-table starforce-table">
            <caption className="visually-hidden">별마다의 확률, 한 번 비용, 평균 횟수와 평균 메소</caption>
            <thead>
              <tr>
                <th scope="col">강화</th>
                <th scope="col">성공</th>
                <th scope="col">파괴</th>
                <th scope="col">한 번 비용</th>
                <th scope="col">평균 횟수</th>
                <th scope="col">평균 메소</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((row) => {
                const spent = result.visits[row.star] * (row.cost + row.destroy * row.destroyCost)
                return (
                  <tr key={row.star}>
                    <th scope="row">
                      {row.star}성 → {Math.min(cap, row.star + row.gain)}성{row.guarded && <span className="sub">파괴 방지</span>}
                    </th>
                    <td>{exact(row.success)}</td>
                    <td>{exact(row.destroy)}</td>
                    <td className="cost-value">{meso(row.cost)}</td>
                    <td>{times(result.visits[row.star])}회</td>
                    <td className="cost-value starforce-bar-cell">
                      {meso(spent)}
                      <span className="starforce-bar" aria-hidden="true">
                        <span style={{ width: `${Math.max(1, (spent / largest) * 100)}%` }} />
                      </span>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
        <p className="hint">
          모든 경우를 계산한 평균이에요 (흉내 강화가 아니라 매번 같은 값이 나와요).
          {result.spread && ` 운에 따른 범위만 ${result.spread.runs.toLocaleString('ko-KR')}번 흉내 내서 어림했어요.`} 확률은 넥슨 공지 기준이에요: 2025년 3월 개편 표에 2026년 3월 변경(스타캐치가 없어지고 그 확률이 늘 적용)을 입혔고, 20성부터는 같은
          규칙으로 계산한 값이에요. 실패해도 별이 내려가지 않아요(2025년 3월부터).
        </p>
        <p className="hint">
          <b>강화 비용은 공식 글에 식이 없어서 커뮤니티에 알려진 식을 썼어요.</b> 게임 화면의 값과 다르면 게임이 맞아요. 할인이 겹칠 때는 MVP와 PC방을 더하고
          썬데이 할인을 곱했어요. 슈페리얼 장비와 아이템마다 다른 한도(아케인셰이드 블레이드 26성 등)는 다루지 않아요.
        </p>
      </section>
    </div>
  )
}
