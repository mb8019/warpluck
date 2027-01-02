import { useEffect, useId, useMemo, useState } from 'react'
import { chancePct } from '../time'
import {
  ELDAIN_RATE,
  ELIF_PER_PULL,
  FAITH_COST,
  loadTrickcal,
  luckOf,
  MAX_COPIES,
  MAX_FAITH,
  MAX_LUCK_PULLS,
  MAX_PLAN_PULLS,
  planEldain,
  saveTrickcal,
} from '../trickcalPlan'
import { PlanChart } from './PlanChart'
import './PlanPanel.css'

/** 숫자의 출처: 엘다인 픽업 공지 (공식 라운지) */
const NOTICE_URL = 'https://game.naver.com/lounge/Trickcal/board/detail/8638594'
const RATE = `${+(ELDAIN_RATE * 100).toFixed(2)}%`
const MAX_ELIF = MAX_PLAN_PULLS * ELIF_PER_PULL

/** 칸에 적은 글을 범위 안의 정수로 (비었거나 숫자가 아니면 0) */
const toInt = (text: string, max: number) => {
  const value = Math.round(Number(text))
  return Number.isFinite(value) ? Math.min(max, Math.max(0, value)) : 0
}

interface NumberFieldProps {
  id: string
  label: string
  note?: string
  max: number
  value: string
  placeholder?: string
  onChange: (text: string) => void
  /** 칸에서 나갈 때 범위 안의 수로 고쳐 적는다 (없으면 적은 그대로 둔다) */
  tidy?: boolean
}

function NumberField({ id, label, note, max, value, placeholder, onChange, tidy = true }: NumberFieldProps) {
  return (
    <div className="plan-field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        className="text-input number-input"
        type="number"
        inputMode="numeric"
        min={0}
        max={max}
        value={value}
        placeholder={placeholder}
        aria-describedby={note ? `${id}-note` : undefined}
        onChange={(event) => onChange(event.target.value)}
        onBlur={() => tidy && onChange(String(toInt(value, max)))}
      />
      {note && (
        <span className="plan-note" id={`${id}-note`}>
          {note}
        </span>
      )}
    </div>
  )
}

/**
 * 트릭컬 리바이브 엘다인 픽업의 뽑기 계획과 지금까지 뽑은 운. 계산은 모두 이 브라우저 안에서 한다 (서버에 보내지 않는다).
 * 공식 공지에 숫자가 있는 엘다인 픽업만 다룬다: ★3 일반 사도 픽업의 확률은 공지에 글로 적혀 있지 않다
 */
export function TrickcalPlan() {
  const [saved] = useState(loadTrickcal)
  const [faith, setFaith] = useState(String(saved.faith))
  const [copies, setCopies] = useState(saved.copies)
  const [pulls, setPulls] = useState(String(saved.pulls))
  const [elif, setElif] = useState('')
  const [tickets, setTickets] = useState('')
  const [luckPulls, setLuckPulls] = useState(saved.luckPulls > 0 ? String(saved.luckPulls) : '')
  const [luckHits, setLuckHits] = useState(saved.luckPulls > 0 ? String(saved.luckHits) : '')
  const id = useId()

  const faithNumber = toInt(faith, MAX_FAITH)
  const pullsNumber = toInt(pulls, MAX_PLAN_PULLS)
  const luckPullsNumber = toInt(luckPulls, MAX_LUCK_PULLS)
  const luckHitsNumber = toInt(luckHits, luckPullsNumber)

  useEffect(
    () => saveTrickcal({ faith: faithNumber, copies, pulls: pullsNumber, luckPulls: luckPullsNumber, luckHits: luckHitsNumber }),
    [faithNumber, copies, pullsNumber, luckPullsNumber, luckHitsNumber],
  )

  const plan = useMemo(() => planEldain(faithNumber, copies, pullsNumber), [faithNumber, copies, pullsNumber])
  const luck = useMemo(() => (luckPullsNumber > 0 ? luckOf(luckPullsNumber, luckHitsNumber) : null), [luckPullsNumber, luckHitsNumber])

  /** 엘리프·티켓을 적으면 뽑을 횟수를 맞춘다 */
  const fromWallet = (nextElif: string, nextTickets: string) => {
    setElif(nextElif)
    setTickets(nextTickets)
    setPulls(String(Math.min(MAX_PLAN_PULLS, Math.floor(toInt(nextElif, MAX_ELIF) / ELIF_PER_PULL) + toInt(nextTickets, MAX_PLAN_PULLS))))
  }

  const target = copies === 1 ? '픽업 사도' : `픽업 사도 ${copies}명`
  const exchange = Math.floor((faithNumber + pullsNumber) / FAITH_COST)

  return (
    <div className="plan">
      <section className="card plan-form" aria-labelledby={`${id}-form`}>
        <div className="card-head">
          <h2 id={`${id}-form`}>지금 상황</h2>
          <span className="badge subtle">엘다인 픽업</span>
        </div>
        <div className="plan-fields">
          <NumberField
            id={`${id}-faith`}
            label="가진 신앙심"
            note={`모집 1회에 1개, ${FAITH_COST}개로 교환 (0~${MAX_FAITH.toLocaleString()})`}
            max={MAX_FAITH}
            value={faith}
            onChange={setFaith}
          />
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-copies`}>
              목표
            </label>
            <select id={`${id}-copies`} className="plan-select" value={copies} onChange={(event) => setCopies(Number(event.target.value))}>
              {Array.from({ length: MAX_COPIES }, (_, index) => index + 1).map((count) => (
                <option key={count} value={count}>
                  픽업 사도 {count}명
                </option>
              ))}
            </select>
          </div>
        </div>
        <div className="plan-fields">
          <NumberField
            id={`${id}-pulls`}
            label="뽑을 횟수"
            max={MAX_PLAN_PULLS}
            value={pulls}
            onChange={(text) => {
              setPulls(text)
              // 횟수를 직접 고치면 재화 칸은 비운다 (서로 다른 숫자가 남지 않게)
              if (toInt(text, MAX_PLAN_PULLS) !== pullsNumber) {
                setElif('')
                setTickets('')
              }
            }}
          />
          <NumberField id={`${id}-elif`} label="또는 엘리프" max={MAX_ELIF} value={elif} placeholder="0" tidy={false} onChange={(text) => fromWallet(text, tickets)} />
          <NumberField id={`${id}-tickets`} label="모집 티켓" max={MAX_PLAN_PULLS} value={tickets} placeholder="0" tidy={false} onChange={(text) => fromWallet(elif, text)} />
        </div>
        <p className="hint">엘리프 {ELIF_PER_PULL}개를 모집 1회로 계산해요. 엘리프나 티켓을 적으면 뽑을 횟수가 맞춰져요. 적은 값은 이 브라우저에 남아요.</p>
      </section>

      <section className="card plan-result" aria-labelledby={`${id}-result`}>
        <div className="card-head">
          <h2 id={`${id}-result`}>결과</h2>
          <span className="badge subtle">신앙심 교환까지 계산</span>
        </div>
        <p className="plan-hero" aria-live="polite">
          <span className="plan-hero-label">
            {pullsNumber.toLocaleString()}회 안에 {target}
            {copies === 1 ? '를' : '을'} 얻을 확률
          </span>
          <strong className="plan-hero-value">{chancePct(plan.chance)}</strong>
        </p>
        <p className="plan-note">
          {plan.worstPulls === 0
            ? `신앙심이 이미 ${(FAITH_COST * copies).toLocaleString()}개라 더 뽑지 않아도 교환할 수 있어요.`
            : exchange > 0
              ? `다 뽑으면 신앙심이 ${(faithNumber + pullsNumber).toLocaleString()}개가 돼서 ${exchange}명까지 교환할 수 있어요.`
              : `다 뽑으면 신앙심이 ${(faithNumber + pullsNumber).toLocaleString()}개예요. 교환까지 ${(FAITH_COST - faithNumber - pullsNumber).toLocaleString()}개 남아요.`}
        </p>
        {plan.worstPulls > 0 && (
          <>
            <dl className="stats">
              <div>
                <dt>평균</dt>
                <dd>{plan.expectedPulls.toFixed(1)}회</dd>
              </div>
              <div>
                <dt>가장 나쁜 경우</dt>
                <dd>{plan.worstPulls.toLocaleString()}회</dd>
              </div>
              <div>
                <dt>1회 확률</dt>
                <dd>{RATE}</dd>
              </div>
            </dl>
            <PlanChart plan={plan} />
            <table className="cost-table plan-table">
              <caption className="visually-hidden">확률별로 필요한 횟수</caption>
              <thead>
                <tr>
                  <th scope="col">얻을 확률</th>
                  <th scope="col">필요한 횟수</th>
                  <th scope="col">엘리프</th>
                  <th scope="col">내 계획</th>
                </tr>
              </thead>
              <tbody>
                {plan.needed.map((row) => (
                  <tr key={row.chance}>
                    <th scope="row">
                      {Math.round(row.chance * 100)}%{row.chance >= 1 && <span className="sub">교환</span>}
                    </th>
                    <td>{row.pulls.toLocaleString()}회</td>
                    <td className="cost-value">{(row.pulls * ELIF_PER_PULL).toLocaleString()}</td>
                    <td>{pullsNumber >= row.pulls ? '충분해요' : `${(row.pulls - pullsNumber).toLocaleString()}회 더`}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </section>

      <section className="card plan-result" aria-labelledby={`${id}-luck`}>
        <div className="card-head">
          <h2 id={`${id}-luck`}>지금까지 뽑은 운</h2>
        </div>
        <div className="plan-fields">
          <NumberField id={`${id}-luck-pulls`} label="뽑은 횟수" max={MAX_LUCK_PULLS} value={luckPulls} placeholder="0" onChange={setLuckPulls} />
          <NumberField
            id={`${id}-luck-hits`}
            label="나온 픽업 사도"
            note="신앙심으로 교환한 사도는 빼고 적어요"
            max={luckPullsNumber}
            value={luckHits}
            placeholder="0"
            onChange={setLuckHits}
          />
        </div>
        {luck ? (
          <>
            <p className="plan-hero" aria-live="polite">
              <span className="plan-hero-label">
                {luckPullsNumber.toLocaleString()}회에 {luckHitsNumber === 0 ? '한 명도 안 나올' : `${luckHitsNumber}명 이상 나올`} 확률
              </span>
              <strong className="plan-hero-value">{chancePct(luckHitsNumber === 0 ? luck.same : luck.more + luck.same)}</strong>
            </p>
            <dl className="stats">
              <div>
                <dt>평균으로 나오는 수</dt>
                <dd>{luck.expected.toFixed(1)}명</dd>
              </div>
              <div>
                <dt>나보다 많이 나온 사람</dt>
                <dd>{chancePct(luck.more)}</dd>
              </div>
              <div>
                <dt>나와 같은 사람</dt>
                <dd>{chancePct(luck.same)}</dd>
              </div>
              <div>
                <dt>나보다 적게 나온 사람</dt>
                <dd>{chancePct(luck.fewer)}</dd>
              </div>
            </dl>
          </>
        ) : (
          <p className="hint">엘다인 픽업에서 뽑은 횟수와 나온 수를 적으면, 같은 만큼 뽑은 사람들과 견줘요.</p>
        )}
      </section>

      <section className="card" aria-labelledby={`${id}-method`}>
        <div className="card-head">
          <h2 id={`${id}-method`}>어떻게 계산하나요</h2>
        </div>
        <ul className="hint how-to">
          <li>
            픽업 확률 {RATE}와 신앙심 {FAITH_COST}개 교환은 <a href={NOTICE_URL} target="_blank" rel="noreferrer">공식 라운지의 엘다인 픽업 공지</a>에 적힌
            숫자예요. 스페셜 픽업 선택 모집도 같은 숫자예요.
          </li>
          <li>공지에 확률이 오르는 구간 이야기가 없어서 매번 {RATE}로 계산해요. 사도가 나와도 신앙심은 그대로 쌓이는 것으로 봐요.</li>
          <li>엘리프 {ELIF_PER_PULL}개는 성격 모집 공지의 1회 값이에요. 픽업 모집도 같다고 봤어요.</li>
          <li>픽업이 끝난 뒤 남은 신앙심이 다음 픽업으로 이어지는지는 공지에서 확인하지 못했어요. 게임 안 안내를 봐 주세요.</li>
          <li>★3 일반 사도 픽업은 확률이 공지에 글로 적혀 있지 않아서 아직 넣지 않았어요.</li>
        </ul>
      </section>
    </div>
  )
}
