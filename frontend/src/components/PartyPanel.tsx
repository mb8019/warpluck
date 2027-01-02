import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { loginHref, syncAccount, useAuth } from '../account'
import { ApiError } from '../api'
import { josa } from '../format'
import {
  addBoss,
  BOSS_CHOICES,
  createParty,
  deleteParty,
  fetchParties,
  inOrder,
  joinParty,
  PARTY_GAMES,
  partyGameName,
  periodOf,
  removeBoss,
  removeMember,
  renameParty,
  resetText,
  setCleared,
  setGoing,
} from '../party'
import type { OpenParty, Parties, Party, PartyBoss, PartyMember } from '../party'
import { dayLabel, httpsUrl } from '../time'
import type { SiteGame } from '../types'
import './PartyPanel.css'

/** 다른 사람이 만든 파티와 체크를 이만큼마다 다시 받는다 (화면을 보고 있는 동안만) */
const REFRESH_MS = 30_000

/** 서버에 시키는 일: 답으로 온 파티 전부로 화면을 바꾼다. 됐으면 true */
type Act = (action: () => Promise<Parties>, now?: (data: Parties) => Parties) => Promise<boolean>

/**
 * 보스 파티: 디스코드로 로그인한 사람끼리 파티를 만들어 이번 주에 갈 보스를 체크하고 같이 본다.
 * 체크는 게임마다 정한 요일·시각(한국 시간)에 서버가 비운다. 어느 게임의 화면에서 열어도 내 파티가 모두 보인다
 */
export function PartyPanel({ game }: { game: SiteGame }) {
  const auth = useAuth()
  if (!auth.ready) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted" role="status">
          로그인했는지 확인하는 중이에요…
        </p>
      </section>
    )
  }
  if (!auth.enabled) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted">디스코드 로그인이 아직 준비 중이라, 켜지면 파티를 만들 수 있어요.</p>
        <Points />
      </section>
    )
  }
  if (!auth.user) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <Points />
        <a className="party-login" href={loginHref(`#${game}/party`)}>
          디스코드로 로그인
        </a>
        <p className="hint">디스코드에서 받는 것은 계정 번호, 이름, 아이디, 프로필 사진뿐이에요. 파티를 만들거나 참가하면 이름·아이디·사진이 로그인한 사람들에게 보여요.</p>
      </section>
    )
  }
  return <Joined game={game} />
}

function Points() {
  return (
    <ul className="party-points">
      <li>로그인하면 만들어 둔 파티가 보이고, 참가 버튼으로 바로 들어가요. 탈퇴도 언제든 할 수 있어요.</li>
      <li>같이 잡을 보스를 넣고, 이번 주에 갈 보스에 각자 체크해요. 누가 가는지 파티원 모두에게 보여요.</li>
      <li>체크는 매주 저절로 비워져요. 메이플스토리는 목요일 0시, 로스트아크는 수요일 오전 6시, 다른 게임은 금요일 0시예요.</li>
    </ul>
  )
}

function Joined({ game }: { game: SiteGame }) {
  const [data, setData] = useState<Parties | null>(null)
  const [error, setError] = useState<string | null>(null)
  /** 파티 기능을 모르는 예전 서버 */
  const [missing, setMissing] = useState(false)
  /** 보낸 순서대로 하나씩: 먼저 보낸 요청의 답이 나중 것을 덮지 않게 */
  const queue = useRef<Promise<unknown>>(Promise.resolve())
  const waiting = useRef(0)
  /** 서버가 마지막으로 준 것: 실패하면 이것으로 되돌린다 */
  const known = useRef<Parties | null>(null)

  const act = useCallback<Act>((action, now) => {
    if (now) setData((current) => current && now(current))
    waiting.current++
    const run = queue.current.then(async () => {
      try {
        const next = await action()
        known.current = next
        // 뒤에 기다리는 일이 있으면 그 답까지 기다린다 (방금 누른 체크가 잠깐 풀려 보이지 않게)
        if (waiting.current === 1) setData(next)
        setError(null)
        setMissing(false)
        return true
      } catch (e) {
        if (e instanceof ApiError && e.status === 401) void syncAccount()
        setError((e as Error).message)
        // 미리 바꿔 그린 것을 되돌린다 (다시 받지도 못하면 마지막으로 받은 것으로). 뒤에 기다리는 일이 있으면 그 답에 맡긴다
        if (now)
          await fetchParties()
            .then((fresh) => (known.current = fresh))
            .catch(() => undefined)
        if (waiting.current === 1) setData(known.current)
        return false
      } finally {
        waiting.current--
      }
    })
    queue.current = run
    return run
  }, [])

  const refresh = useCallback(
    () =>
      act(() =>
        fetchParties().catch((e) => {
          if (e instanceof ApiError && e.status === 404) setMissing(true)
          throw e
        }),
      ),
    [act],
  )

  useEffect(() => {
    void refresh()
  }, [refresh])

  useEffect(() => {
    // 기다리는 일이 있으면 그 답에 새 자료가 온다
    const look = () => {
      if (document.visibilityState === 'visible' && waiting.current === 0) void refresh()
    }
    const timer = window.setInterval(look, REFRESH_MS)
    document.addEventListener('visibilitychange', look)
    return () => {
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', look)
    }
  }, [refresh])

  if (missing) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted">보스 파티는 아직 준비 중이에요. 잠시 후 다시 열어 주세요.</p>
      </section>
    )
  }
  return (
    <>
      {error && (
        <div className="card party-error error" role="alert">
          <p>{error}</p>
          <button type="button" className="ghost" onClick={() => void refresh()}>
            다시 받기
          </button>
        </div>
      )}
      {!data && !error && (
        <p className="card muted" role="status">
          파티를 받는 중이에요…
        </p>
      )}
      {data?.parties.map((party) => <PartyCard key={party.id} party={party} act={act} />)}
      {data && <OpenCard parties={data.open ?? []} current={game} act={act} />}
      {data && <CreateCard key={game} first={data.parties.length === 0} current={game} act={act} />}
    </>
  )
}

/** 참가할 수 있는 파티: 지금 보고 있는 게임의 파티를 먼저 */
function OpenCard({ parties, current, act }: { parties: OpenParty[]; current: SiteGame; act: Act }) {
  const [busy, setBusy] = useState(false)
  const join = async (party: OpenParty) => {
    setBusy(true)
    // 둘째 값은 바꾸는 것이 없다: 참가하지 못하면(그 사이 없어졌거나 꽉 찼으면) 목록을 다시 받게 한다
    await act(
      () => joinParty(party.id),
      (data) => data,
    )
    setBusy(false)
  }
  const sorted = [...parties.filter((party) => party.game === current), ...parties.filter((party) => party.game !== current)]
  return (
    <section className="card party" aria-labelledby="party-open">
      <h2 id="party-open">참가할 수 있는 파티</h2>
      {sorted.length === 0 ? (
        <p className="muted">지금은 다른 파티가 없어요. 아래에서 파티를 만들면 로그인한 사람들에게 보여요.</p>
      ) : (
        <>
          <p className="hint">참가하면 내 디스코드 이름·아이디·사진이 로그인한 사람들에게 보여요.</p>
          <ul className="party-open">
            {sorted.map((party) => (
              <li key={party.id}>
                <div>
                  <h3>
                    {party.name} <span className="tag">{partyGameName(party.game)}</span>
                  </h3>
                  <ul className="party-members" aria-label={`${party.name} 파티원`}>
                    {party.members.map((member) => (
                      <li key={member.id}>
                        <Who member={member} />
                      </li>
                    ))}
                  </ul>
                  <p className="hint">{party.bosses.length > 0 ? party.bosses.join(' · ') : '아직 넣은 보스가 없어요'}</p>
                </div>
                <button type="button" className="primary" disabled={busy || party.full} aria-label={party.full ? undefined : `${party.name} 참가`} onClick={() => void join(party)}>
                  {party.full ? '자리 없음' : '참가'}
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  )
}

/** current: 지금 보고 있는 게임 (처음에 골라져 있다) */
function CreateCard({ first, current, act }: { first: boolean; current: SiteGame; act: Act }) {
  const [game, setGame] = useState<string>(current)
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)
  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    if (await act(() => createParty(game, name))) setName('')
    setBusy(false)
  }
  return (
    <section className="card party" aria-labelledby="party-create">
      <h2 id="party-create">{first ? '파티 만들기' : '파티 더 만들기'}</h2>
      {first && <Points />}
      <form className="party-form" onSubmit={(event) => void submit(event)}>
        <label htmlFor="party-game">게임</label>
        <select id="party-game" className="party-input" value={game} onChange={(event) => setGame(event.target.value)}>
          {PARTY_GAMES.map((slug) => (
            <option key={slug} value={slug}>
              {partyGameName(slug)}
            </option>
          ))}
        </select>
        <p className="hint">체크는 매주 {resetText(game)}에 비워져요.</p>
        <label htmlFor="party-name">파티 이름</label>
        <input id="party-name" className="party-input" value={name} maxLength={20} placeholder="예: 목요일 파티" autoComplete="off" onChange={(event) => setName(event.target.value)} />
        <button type="submit" className="primary" disabled={busy || !name.trim()}>
          만들기
        </button>
      </form>
      <p className="hint">파티 이름·보스·파티원은 로그인한 사람 모두에게 보이고, 누구나 참가할 수 있어요. 체크는 파티원에게만 보여요. 한 파티에 12명까지, 파티는 10개까지 들어갈 수 있어요.</p>
    </section>
  )
}

/** "1월 6일 (수) 오전 6시", 자정이면 "1월 7일 (목) 0시" (한국 시간) */
const resetAt = (iso: string) => {
  const hour = (Date.parse(iso) / 3_600_000 + 9) % 24
  return `${dayLabel(iso)} ${hour === 0 ? '0시' : `${hour < 12 ? '오전' : '오후'} ${hour % 12 || 12}시`}`
}

/** 프로필 사진. 없거나 못 받으면(사진을 바꿔 예전 주소가 사라진 때) 이름의 첫 글자 */
function Face({ member }: { member: PartyMember }) {
  const [broken, setBroken] = useState<string | null>(null)
  const url = httpsUrl(member.avatar)
  return url && url !== broken ? (
    <img className="party-face" src={url} alt="" width="24" height="24" loading="lazy" referrerPolicy="no-referrer" onError={() => setBroken(url)} />
  ) : (
    <span className="party-face" aria-hidden="true" data-initial={[...member.name][0]} />
  )
}

/** 누구인지: 사진, 이름, 디스코드 아이디 (이름은 남과 똑같이 바꿀 수 있어서 하나뿐인 아이디를 같이 보인다) */
function Who({ member }: { member: PartyMember }) {
  return (
    <span className="party-who">
      <Face member={member} />
      <span>
        {member.name}
        {member.me && ' (나)'} {member.username && <small>@{member.username}</small>}
      </span>
    </span>
  )
}

function PartyCard({ party, act }: { party: Party; act: Act }) {
  const [adding, setAdding] = useState(false)
  const [managing, setManaging] = useState(false)
  const [leaving, setLeaving] = useState(false)
  const id = `party-${party.id}`
  const bosses = inOrder(party.bosses)
  const cleared = bosses.filter((boss) => boss.cleared).length
  // 레이드를 "마리"로 세면 어색하다
  const unit = party.game === 'maplestory' ? '마리' : '개'
  const monthly = bosses.some((boss) => boss.period === 'month')
  const me = party.members.find((member) => member.me)
  const leader = party.members[0]?.me === true
  const mine = me ? bosses.filter((boss) => boss.going.includes(me.id)).length : 0
  return (
    <section className="card party" aria-labelledby={id}>
      <div className="party-head">
        <h2 id={id}>
          {party.name} <span className="tag">{partyGameName(party.game)}</span>
        </h2>
        <ul className="party-members" aria-label="파티원">
          {party.members.map((member) => (
            <li key={member.id}>
              <Who member={member} />
            </li>
          ))}
        </ul>
      </div>
      {bosses.length === 0 ? (
        <p className="muted">아직 넣은 보스가 없어요. 아래 "보스 넣기·빼기"에서 같이 잡을 보스를 골라 주세요.</p>
      ) : (
        <>
          <p className="party-sum">
            <b>
              {bosses.length}
              {unit} 중 {cleared}
              {unit}
            </b>{' '}
            잡았고, 나는 {mine}
            {unit}에 가요.
          </p>
          <ul className="party-bosses">
            {bosses.map((boss) => (
              <BossRow key={boss.id} party={party} boss={boss} me={me?.id ?? ''} removable={adding} act={act} />
            ))}
          </ul>
          <p className="hint">
            체크는 {resetAt(party.weekEnds)}에 비워져요.{monthly && ` 월간 보스는 ${resetAt(party.monthEnds)}예요.`}
          </p>
        </>
      )}
      <div className="party-actions">
        <button type="button" className="ghost" aria-expanded={adding} onClick={() => setAdding(!adding)}>
          {adding ? '보스 넣기 닫기' : '보스 넣기·빼기'}
        </button>
        {leader && (
          <button type="button" className="ghost" aria-expanded={managing} onClick={() => setManaging(!managing)}>
            {managing ? '파티 관리 닫기' : '파티 관리'}
          </button>
        )}
        {me && !leaving && (
          <button type="button" className="ghost" aria-label={`${party.name} 탈퇴`} onClick={() => setLeaving(true)}>
            탈퇴
          </button>
        )}
      </div>
      {me && leaving && (
        <Confirm
          text={
            party.members.length === 1
              ? '탈퇴하면 아무도 없어서 파티가 없어져요. 탈퇴할까요?'
              : `${josa(party.name, '을', '를')} 탈퇴할까요? 내 체크가 지워져요.${leader ? ' 다음으로 들어온 사람이 파티장이 돼요.' : ''}`
          }
          button="탈퇴하기"
          onYes={() => {
            setLeaving(false)
            void act(() => removeMember(party.id, me.id))
          }}
          onNo={() => setLeaving(false)}
        />
      )}
      {adding && <BossPicker party={party} act={act} />}
      {managing && leader && <Manage party={party} act={act} />}
      {party.members.length === 1 && !managing && <p className="hint">지금은 혼자예요. 디스코드로 로그인한 사람은 누구나 이 화면에서 참가할 수 있어요.</p>}
    </section>
  )
}

/** 화면의 파티 자료에서 보스 하나만 바꾼 것 (누르자마자 보이게) */
const patched = (data: Parties, partyId: string, bossId: string, change: (boss: PartyBoss) => PartyBoss): Parties => ({
  ...data,
  parties: data.parties.map((party) => (party.id === partyId ? { ...party, bosses: party.bosses.map((boss) => (boss.id === bossId ? change(boss) : boss)) } : party)),
})

function BossRow({ party, boss, me, removable, act }: { party: Party; boss: PartyBoss; me: string; removable: boolean; act: Act }) {
  const going = boss.going.includes(me)
  const goers = party.members.filter((member) => boss.going.includes(member.id))
  return (
    <li data-cleared={boss.cleared || undefined}>
      <div className="party-boss">
        <b>{boss.name}</b>
        {boss.period === 'month' && <span className="tag">월간</span>}
        {boss.cleared && <span className="tag party-done">잡았어요</span>}
        {goers.length === 0 ? (
          <span className="party-going">아직 간다는 사람이 없어요</span>
        ) : (
          <span className="party-going">
            {goers.length}명
            {goers.map((member) => (
              <span key={member.id} className="party-who" title={member.username ? `@${member.username}` : undefined}>
                <Face member={member} />
                <span>{member.name}</span>
              </span>
            ))}
          </span>
        )}
      </div>
      <div className="party-checks">
        <label>
          <input
            type="checkbox"
            checked={going}
            onChange={() =>
              void act(
                () => setGoing(party.id, boss.id, !going),
                (data) => patched(data, party.id, boss.id, (b) => ({ ...b, going: going ? b.going.filter((id) => id !== me) : [...b.going, me] })),
              )
            }
          />
          <span>
            <span className="visually-hidden">{boss.name} </span>갈게요
          </span>
        </label>
        <label>
          <input
            type="checkbox"
            checked={boss.cleared}
            onChange={() =>
              void act(
                () => setCleared(party.id, boss.id, !boss.cleared),
                (data) => patched(data, party.id, boss.id, (b) => ({ ...b, cleared: !boss.cleared })),
              )
            }
          />
          <span>
            <span className="visually-hidden">{boss.name} </span>잡음
          </span>
        </label>
        {removable && (
          <button type="button" className="ghost small" onClick={() => void act(() => removeBoss(party.id, boss.id))} aria-label={`${boss.name} 빼기`}>
            빼기
          </button>
        )}
      </div>
    </li>
  )
}

function BossPicker({ party, act }: { party: Party; act: Act }) {
  const [name, setName] = useState('')
  // 보스 표는 메이플스토리 것만 있다. 다른 게임은 이름을 직접 적는다
  const listed = party.game === 'maplestory'
  const added = new Map(party.bosses.map((boss) => [boss.name, boss.id]))
  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (await act(() => addBoss(party.id, name, listed ? periodOf(name) : 'week'))) setName('')
  }
  return (
    <div className="party-box">
      <h3>{listed ? '보스 고르기' : '보스·레이드 넣기'}</h3>
      {listed && <p className="hint">난이도를 누르면 파티에 들어가고, 다시 누르면 빠져요.</p>}
      {listed && (
      <ul className="party-choices">
        {BOSS_CHOICES.map((choice) => (
          <li key={choice.boss + choice.period}>
            <span>
              {choice.boss}
              {choice.period === 'month' && ' (월간)'}
            </span>
            <span className="party-tiers">
              {choice.tiers.map((tier) => {
                const id = added.get(tier.name)
                return (
                  <button
                    key={tier.name}
                    type="button"
                    className="chip"
                    aria-pressed={id !== undefined}
                    aria-label={tier.name}
                    onClick={() => void act(() => (id === undefined ? addBoss(party.id, tier.name, choice.period) : removeBoss(party.id, id)))}
                  >
                    {tier.label}
                  </button>
                )
              })}
            </span>
          </li>
        ))}
      </ul>
      )}
      <form className="party-form" onSubmit={(event) => void submit(event)}>
        <label htmlFor={`party-custom-${party.id}`}>{listed ? '목록에 없으면 직접 적기' : '보스나 레이드 이름'}</label>
        <input
          id={`party-custom-${party.id}`}
          className="party-input"
          value={name}
          maxLength={30}
          placeholder="예: 길드 레이드"
          autoComplete="off"
          onChange={(event) => setName(event.target.value)}
        />
        <button type="submit" className="ghost" disabled={!name.trim()}>
          넣기
        </button>
      </form>
    </div>
  )
}

/** 묻고 나서 하는 일 */
interface Ask {
  text: string
  button: string
  action: () => Promise<Parties>
}

/** 되돌릴 수 없는 일을 하기 전에 한 번 더 묻는다 */
function Confirm({ text, button, onYes, onNo }: { text: string; button: string; onYes: () => void; onNo: () => void }) {
  return (
    <div className="confirm" role="group" aria-label="확인">
      <span>{text}</span>
      <button type="button" className="danger" onClick={onYes}>
        {button}
      </button>
      <button type="button" className="ghost" onClick={onNo}>
        취소
      </button>
    </div>
  )
}

/** 파티장만 보는 것: 내보내기, 이름 바꾸기, 없애기 */
function Manage({ party, act }: { party: Party; act: Act }) {
  const [name, setName] = useState(party.name)
  const [ask, setAsk] = useState<Ask | null>(null)
  const submit = (event: FormEvent) => {
    event.preventDefault()
    void act(() => renameParty(party.id, name))
  }
  return (
    <div className="party-box">
      <h3>파티원 {party.members.length}명</h3>
      <ul className="party-people">
        {party.members.map((member, index) => (
          <li key={member.id}>
            <span className="party-person">
              <Who member={member} />
              {index === 0 && <span className="tag">파티장</span>}
            </span>
            {!member.me && (
              <button
                type="button"
                className="ghost small"
                aria-label={`${member.name} 내보내기`}
                onClick={() => setAsk({ text: `${member.name}${member.username ? `(@${member.username})` : ''} 님을 내보낼까요? 이 파티에는 다시 들어올 수 없어요.`, button: '내보내기', action: () => removeMember(party.id, member.id) })}
              >
                내보내기
              </button>
            )}
          </li>
        ))}
      </ul>

      <form className="party-form" onSubmit={submit}>
        <label htmlFor={`party-rename-${party.id}`}>파티 이름</label>
        <input id={`party-rename-${party.id}`} className="party-input" value={name} maxLength={20} autoComplete="off" onChange={(event) => setName(event.target.value)} />
        <button type="submit" className="ghost" disabled={!name.trim() || name.trim() === party.name}>
          이름 바꾸기
        </button>
      </form>

      {ask ? (
        <Confirm
          text={ask.text}
          button={ask.button}
          onYes={() => {
            setAsk(null)
            void act(ask.action)
          }}
          onNo={() => setAsk(null)}
        />
      ) : (
        party.members.length > 1 && (
          <div className="party-actions">
            <button
              type="button"
              className="danger"
              onClick={() => setAsk({ text: '파티를 지울까요? 모든 파티원에게서 사라지고 되돌릴 수 없어요.', button: '없애기', action: () => deleteParty(party.id) })}
            >
              파티 없애기
            </button>
          </div>
        )
      )}
    </div>
  )
}
