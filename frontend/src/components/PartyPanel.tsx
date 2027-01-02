import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { loginHref, syncAccount, useAuth } from '../account'
import { ApiError } from '../api'
import { josa } from '../format'
import {
  addBoss,
  BOSS_CHOICES,
  createParty,
  deleteParty,
  fetchInvited,
  fetchParties,
  inOrder,
  inviteLink,
  joinParty,
  PARTY_GAMES,
  partyGameName,
  periodOf,
  removeBoss,
  removeMember,
  renameParty,
  renewInvite,
  resetText,
  setCleared,
  setGoing,
} from '../party'
import type { Invited, Parties, Party, PartyBoss, PartyMember } from '../party'
import { forgetInvite, useInvite } from '../partyInvite'
import { dayLabel, httpsUrl } from '../time'
import type { SiteGame } from '../types'
import './PartyPanel.css'

/** 친구가 체크한 것을 이만큼마다 다시 받는다 (화면을 보고 있는 동안만) */
const REFRESH_MS = 30_000

/** 서버에 시키는 일: 답으로 온 파티 전부로 화면을 바꾼다. 됐으면 true */
type Act = (action: () => Promise<Parties>, now?: (data: Parties) => Parties) => Promise<boolean>

/**
 * 보스 파티: 디스코드로 로그인한 사람끼리 파티를 만들어 이번 주에 갈 보스를 체크하고 같이 본다.
 * 체크는 게임마다 정한 요일·시각(한국 시간)에 서버가 비운다. 어느 게임의 화면에서 열어도 내 파티가 모두 보인다
 */
export function PartyPanel({ game }: { game: SiteGame }) {
  const auth = useAuth()
  const invite = useInvite()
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
        <h2 id="party-title">{invite ? '보스 파티에 초대받았어요' : '보스 파티'}</h2>
        {invite ? <p>디스코드로 로그인하면 어느 파티인지 보고 들어갈 수 있어요.</p> : <Points />}
        {/* 초대값은 로그인 주소에 싣지 않는다 (서버 기록과 디스코드에 남는다). 이 탭이 기억하고 있다가 돌아오면 쓴다 */}
        <a className="party-login" href={loginHref(`#${game}/party`)}>
          디스코드로 로그인
        </a>
        <p className="hint">디스코드에서 받는 것은 계정 번호, 이름, 아이디, 프로필 사진뿐이에요. 파티에 들어가면 이름·아이디·사진이 그 파티 사람들에게 보여요.</p>
      </section>
    )
  }
  return <Joined invite={invite} game={game} />
}

function Points() {
  return (
    <ul className="party-points">
      <li>파티를 만들고 초대 링크를 보내면 친구가 들어와요.</li>
      <li>같이 잡을 보스를 넣고, 이번 주에 갈 보스에 각자 체크해요. 누가 가는지 파티원 모두에게 보여요.</li>
      <li>체크는 매주 저절로 비워져요. 메이플스토리는 목요일 0시, 로스트아크는 수요일 오전 5시, 다른 게임은 금요일 0시예요.</li>
    </ul>
  )
}

function Joined({ invite, game }: { invite: string | null; game: SiteGame }) {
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

  const shared = (data?.parties.length ?? 0) > 0
  useEffect(() => {
    if (!shared) return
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
  }, [shared, refresh])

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
      {invite && <InviteCard key={invite} invite={invite} act={act} />}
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
      {data && <CreateCard key={game} first={data.parties.length === 0} current={game} act={act} />}
    </>
  )
}

/** 초대 링크로 왔을 때: 어느 파티인지 보고 들어갈지 고른다 */
function InviteCard({ invite, act }: { invite: string; act: Act }) {
  const [invited, setInvited] = useState<Invited | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  useEffect(() => {
    let gone = false
    fetchInvited(invite)
      .then((found) => !gone && setInvited(found))
      .catch((e) => !gone && setError((e as Error).message))
    return () => {
      gone = true
    }
  }, [invite])
  const join = async () => {
    setBusy(true)
    if (await act(() => joinParty(invite))) forgetInvite()
    else setBusy(false)
  }
  return (
    <section className="card party-invited" aria-labelledby="party-invited">
      <h2 id="party-invited">초대받은 파티</h2>
      {error ? (
        <p role="alert">{error}</p>
      ) : !invited ? (
        <p className="muted" role="status">
          어느 파티인지 확인하는 중이에요…
        </p>
      ) : invited.joined ? (
        <p>
          <b>{invited.name}</b> ({partyGameName(invited.game)}) 파티에는 이미 들어와 있어요.
        </p>
      ) : (
        <p>
          <b>{invited.name}</b> ({partyGameName(invited.game)}) 파티예요. 지금 {invited.members}명이 있어요. 들어가면 내 디스코드 이름·아이디·사진이 파티원에게 보여요.
        </p>
      )}
      <div className="party-actions">
        {invited && !invited.joined && (
          <button type="button" className="primary" disabled={busy} onClick={() => void join()}>
            들어가기
          </button>
        )}
        <button type="button" className="ghost" disabled={busy} onClick={forgetInvite}>
          {invited && !invited.joined ? '안 들어가기' : '닫기'}
        </button>
      </div>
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
      <p className="hint">이름과 보스는 들어온 파티원에게만 보여요. 한 파티에 12명까지, 파티는 10개까지 들어갈 수 있어요.</p>
    </section>
  )
}

/** "1월 6일 (수) 오전 5시", 자정이면 "1월 7일 (목) 0시" (한국 시간) */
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
  const id = `party-${party.id}`
  const bosses = inOrder(party.bosses)
  const cleared = bosses.filter((boss) => boss.cleared).length
  // 레이드를 "마리"로 세면 어색하다
  const unit = party.game === 'maplestory' ? '마리' : '개'
  const monthly = bosses.some((boss) => boss.period === 'month')
  const me = party.members.find((member) => member.me)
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
        <button type="button" className="ghost" aria-expanded={managing} onClick={() => setManaging(!managing)}>
          {managing ? '초대·관리 닫기' : '초대·관리'}
        </button>
      </div>
      {adding && <BossPicker party={party} act={act} />}
      {managing && <Manage party={party} act={act} />}
      {party.members.length === 1 && !managing && <p className="hint">지금은 혼자예요. "초대·관리"에서 초대 링크를 복사해 친구에게 보내 주세요.</p>}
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

function Manage({ party, act }: { party: Party; act: Act }) {
  /** 복사한 링크와 그 결과: 링크가 바뀌면 더 보이지 않는다 */
  const [copied, setCopied] = useState<{ link: string; text: string } | null>(null)
  const [name, setName] = useState(party.name)
  const [ask, setAsk] = useState<Ask | null>(null)
  const me = party.members.find((member) => member.me)
  const leader = party.members[0]?.me === true
  const link = inviteLink(party)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(link)
      setCopied({ link, text: '복사했어요. 친구에게 붙여 보내 주세요.' })
    } catch {
      setCopied({ link, text: '복사하지 못했어요. 링크를 길게 눌러 직접 복사해 주세요.' })
    }
  }
  const submit = (event: FormEvent) => {
    event.preventDefault()
    void act(() => renameParty(party.id, name))
  }
  return (
    <div className="party-box">
      <h3>초대 링크</h3>
      <div className="party-link">
        <input className="party-input" readOnly value={link} aria-label="초대 링크" onFocus={(event) => event.target.select()} />
        <button type="button" className="ghost" onClick={() => void copy()}>
          복사
        </button>
      </div>
      <p className="hint" role="status">
        {copied?.link === link ? copied.text : '이 링크를 받은 사람은 누구나 디스코드로 로그인하고 들어올 수 있어요. 아는 사람에게만 보내 주세요.'}
      </p>

      <h3>파티원 {party.members.length}명</h3>
      <ul className="party-people">
        {party.members.map((member, index) => (
          <li key={member.id}>
            <span className="party-person">
              <Who member={member} />
              {index === 0 && <span className="tag">파티장</span>}
            </span>
            {leader && !member.me && (
              <button
                type="button"
                className="ghost small"
                aria-label={`${member.name} 내보내기`}
                onClick={() => setAsk({ text: `${member.name}${member.username ? `(@${member.username})` : ''} 님을 내보낼까요? 초대 링크도 새로 바뀌어요.`, button: '내보내기', action: () => removeMember(party.id, member.id) })}
              >
                내보내기
              </button>
            )}
          </li>
        ))}
      </ul>

      {leader && (
        <form className="party-form" onSubmit={submit}>
          <label htmlFor={`party-rename-${party.id}`}>파티 이름</label>
          <input id={`party-rename-${party.id}`} className="party-input" value={name} maxLength={20} autoComplete="off" onChange={(event) => setName(event.target.value)} />
          <button type="submit" className="ghost" disabled={!name.trim() || name.trim() === party.name}>
            이름 바꾸기
          </button>
        </form>
      )}

      {ask ? (
        <div className="confirm" role="group" aria-label="확인">
          <span>{ask.text}</span>
          <button
            type="button"
            className="danger"
            onClick={() => {
              setAsk(null)
              void act(ask.action)
            }}
          >
            {ask.button}
          </button>
          <button type="button" className="ghost" onClick={() => setAsk(null)}>
            취소
          </button>
        </div>
      ) : (
        <div className="party-actions">
          {leader && (
            <button
              type="button"
              className="ghost"
              onClick={() => setAsk({ text: '초대 링크를 새로 만들까요? 예전 링크로는 들어올 수 없게 돼요.', button: '새로 만들기', action: () => renewInvite(party.id) })}
            >
              초대 링크 새로 만들기
            </button>
          )}
          {me && (
            <button
              type="button"
              className="ghost"
              onClick={() =>
                setAsk({
                  text:
                    party.members.length === 1
                      ? '나가면 아무도 없어서 파티가 없어져요. 나갈까요?'
                      : `${josa(party.name, '을', '를')} 나갈까요?${leader ? ' 다음으로 들어온 사람이 파티장이 돼요.' : ''}`,
                  button: '나가기',
                  action: () => removeMember(party.id, me.id),
                })
              }
            >
              파티 나가기
            </button>
          )}
          {leader && party.members.length > 1 && (
            <button
              type="button"
              className="danger"
              onClick={() => setAsk({ text: '파티를 지울까요? 모든 파티원에게서 사라지고 되돌릴 수 없어요.', button: '없애기', action: () => deleteParty(party.id) })}
            >
              파티 없애기
            </button>
          )}
        </div>
      )}
    </div>
  )
}
