import { useEffect, useRef, useState, type ChangeEvent } from 'react'
import { deleteSaved, startAnalysis, waitForJob } from '../api'
import { localDataChanged, useAuth } from '../account'
import { applyBackup, backupDateLabel, backupFileName, clearLocal as clearLocalData, describeBackup, makeBackup, MAX_BACKUP_BYTES, readBackup, type BackupFile } from '../backup'
import { HOYO_GAMES, hoyoLinksIn } from '../batch'
import { saveBlob } from '../download'
import { GAME_ORDER, GUIDES } from '../games'
import { InstallSection } from './InstallHint'
import type { GameSlug, JobView, SiteGame } from '../types'
import './PrivacyPanel.css'

/** 이 브라우저 자료를 파일로 내보내고 가져오는 단계 */
type BackupStep =
  | { kind: 'idle' }
  | { kind: 'exported'; name: string }
  | { kind: 'confirm'; backup: BackupFile }
  | { kind: 'imported' }
  | { kind: 'error'; message: string }

type Step =
  | { kind: 'idle' }
  | { kind: 'checking'; note: string }
  | { kind: 'confirm'; job: JobView }
  | { kind: 'deleting'; job: JobView }
  | { kind: 'done'; message: string }
  | { kind: 'error'; message: string }

interface Props {
  /** 지금 고른 게임 (뽑기 기록을 저장할 수 있는 게임이면 그 게임을 먼저 고른다) */
  game: SiteGame
}

/** 뽑기 기록을 저장할 수 있는 게임이면 그 게임 (블루 아카이브·길티기어·림버스는 null) */
const savable = (game: SiteGame): GameSlug | null => (GAME_ORDER.includes(game as GameSlug) ? (game as GameSlug) : null)

/** 붙여넣은 글에서 고른 게임의 기록 URL (PowerShell 결과에 세 게임 URL이 같이 있어도 고른 게임 것만) */
function linkFor(game: GameSlug, text: string): string {
  if (!HOYO_GAMES.includes(game)) return text.trim()
  return hoyoLinksIn(text).find((link) => link.game === game)?.url ?? text.trim()
}

/** 안내: 비공식 팬 사이트, 서버·브라우저에 남는 것, 지우는 방법 */
export function PrivacyPanel({ game }: Props) {
  const [target, setTarget] = useState<GameSlug>(() => savable(game) ?? 'genshin')
  const [url, setUrl] = useState('')
  const [step, setStep] = useState<Step>({ kind: 'idle' })
  const [localCleared, setLocalCleared] = useState<'idle' | 'confirm' | 'done'>('idle')
  const [backup, setBackup] = useState<BackupStep>({ kind: 'idle' })
  const fileInput = useRef<HTMLInputElement>(null)
  const auth = useAuth()
  const alive = useRef(true)

  useEffect(() => {
    alive.current = true
    return () => {
      alive.current = false
    }
  }, [])

  // 사이드바에서 기록을 저장할 수 있는 게임으로 바꾸면 지우기 칸도 그 게임으로 (확인 중일 때는 그대로)
  const busy = step.kind === 'checking' || step.kind === 'deleting'
  const followed = savable(game)
  useEffect(() => {
    if (followed && !busy) {
      setTarget(followed)
      setStep((current) => (current.kind === 'confirm' ? { kind: 'idle' } : current))
    }
    // 확인이 끝날 때가 아니라 게임을 바꿀 때만 따라간다 (busy는 일부러 빼 둔다)
  }, [followed])

  const guide = GUIDES[target]

  /** 기록 URL로 계정 주인인지 확인한다 (운 분석과 같은 작업. 저장한 계정이면 작업이 저장 상태를 알려 준다) */
  const check = async () => {
    const link = linkFor(target, url)
    if (!link) return
    setStep({ kind: 'checking', note: '기록 URL을 확인하는 중이에요…' })
    try {
      const started = await startAnalysis(target, link, false)
      const job = await waitForJob(
        started.id,
        (latest) => {
          if (alive.current && latest.progress) setStep({ kind: 'checking', note: `기록 URL을 확인하는 중이에요… (${latest.progress.bannerLabel})` })
        },
        () => alive.current,
      )
      if (!alive.current) return
      if (job.status === 'FAILED' || !job.report) throw new Error(job.error?.detail ?? '기록 URL을 확인하지 못했어요.')
      if (!job.saved) {
        setStep({ kind: 'done', message: `${guide.short} UID ${job.report.uid ?? ''}로 저장된 기록이 없어요. 지울 것이 없어요.` })
        return
      }
      setStep({ kind: 'confirm', job })
    } catch (e) {
      if (alive.current) setStep({ kind: 'error', message: (e as Error).message })
    }
  }

  const remove = async (job: JobView) => {
    setStep({ kind: 'deleting', job })
    try {
      await deleteSaved(job.id)
      if (!alive.current) return
      setUrl('')
      setStep({
        kind: 'done',
        message: `${GUIDES[job.game].short} UID ${job.report?.uid ?? ''}의 저장 기록 ${(job.saved?.storedRecords ?? 0).toLocaleString()}개를 지웠어요.`,
      })
    } catch (e) {
      if (alive.current) setStep({ kind: 'error', message: (e as Error).message })
    }
  }

  const clearLocal = () => {
    try {
      clearLocalData()
    } catch {
      // 저장소를 쓸 수 없는 브라우저면 남은 것도 없다
    }
    // 화면들이 쥐고 있던 사용완료 체크도 비운다. 로그인해 있으면 계정의 체크를 다시 받는다
    localDataChanged()
    setLocalCleared('done')
  }

  /** 이 브라우저의 워프럭 자료를 파일로 내려받는다 (서버로 보내지 않는다) */
  const exportLocal = () => {
    const file = makeBackup()
    if (!file || Object.keys(file.data).length === 0) {
      setBackup({ kind: 'error', message: '이 브라우저에 내보낼 자료가 없어요.' })
      return
    }
    const name = backupFileName()
    saveBlob(new Blob([JSON.stringify(file, null, 2)], { type: 'application/json' }), name)
    setBackup({ kind: 'exported', name })
  }

  /** 고른 파일을 읽어서 무엇이 들어 있는지 보여 준다 (바꾸기 전에 한 번 묻는다) */
  const pickFile = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0]
    // 같은 파일을 다시 골라도 읽게 비워 둔다
    event.target.value = ''
    if (!file) return
    if (file.size > MAX_BACKUP_BYTES) {
      setBackup({ kind: 'error', message: '파일이 너무 커요. 워프럭에서 내보낸 파일인지 확인해 주세요.' })
      return
    }
    try {
      const read = readBackup(await file.text())
      if (!alive.current) return
      setBackup(read.ok ? { kind: 'confirm', backup: read.backup } : { kind: 'error', message: read.message })
    } catch {
      if (alive.current) setBackup({ kind: 'error', message: '파일을 읽지 못했어요.' })
    }
  }

  const importLocal = (file: BackupFile) => {
    const applied = applyBackup(file)
    // 가져온 사용완료 체크를 화면에 반영한다. 로그인해 있으면 계정에도 더한다
    localDataChanged()
    setBackup(applied ? { kind: 'imported' } : { kind: 'error', message: '이 브라우저에 저장하지 못했어요. 사생활 보호 모드라면 일반 창에서 다시 해 보세요.' })
  }

  return (
    <div className="privacy">
      <section className="card privacy-section" aria-labelledby="privacy-about">
        <h2 id="privacy-about">이 사이트</h2>
        <ul>
          <li>
            워프럭은 개인이 만든 <b>비공식 팬 사이트</b>예요. HoYoverse, Kuro Games, NEXON Games, Yostar, Arc System Works, Project Moon, Nimble Neuron과
            관계없어요.
          </li>
          <li>게임 이름과 캐릭터·무기·학생 그림, 공지 이미지 같은 게임 자료의 권리는 각 회사에 있어요.</li>
          <li>광고나 유료 기능은 없어요.</li>
        </ul>
      </section>

      <section className="card privacy-section" aria-labelledby="privacy-stored">
        <h2 id="privacy-stored">서버에 남는 것</h2>
        <ul>
          <li>
            <b>"UID로 저장하기"를 누른 계정만</b> 게임, UID, 뽑기 기록(이름, 등급, 배너, 뽑은 시각), 마지막으로 불러온 때, 같이 연결한
            계정을 저장해요. 저장한 UID를 아는 사람은 누구나 그 분석 결과를 볼 수 있어요.
          </li>
          <li>
            저장한 계정은 <b>운 비교 목록</b>에 올라가서, 가린 UID(예: 81****678)와 직접 적은 메모, 등록한 날과 마지막으로 저장한 때가 운 비교 화면에서 누구에게나 보여요. 이 기능이
            생기기 전에 저장한 계정도 같아요. UID 전체는 목록에 내보내지 않지만 가운데 몇 자리만 가리는 것이라, UID를 꼭 숨겨야 하면 목록에서 내려
            주세요. 메모에는 실명이나 연락처를 적지 마세요. 기록 URL로 다시 불러오면 결과의 저장 칸에서 메모를 고치거나 목록에서 내릴 수 있어요.
          </li>
          <li>
            기록 URL(authkey)과 게임 계정의 비밀번호·로그인 정보는 저장하지 않아요. 저장하지 않은 분석 결과는 서버 메모리에 30분만 있다가
            사라져요.
          </li>
          <li>
            메이플스토리 스타포스 운 분석에 넣은 <b>넥슨 API 키</b>는 넥슨에서 강화 기록을 받는 동안만 쓰고, 서버에도 로그에도 이 브라우저에도 저장하지 않아요.
            받은 강화 기록도 서버에 남기지 않고(캐릭터 이름과 월드는 화면으로 보내지도 않아요), 이 탭을 닫거나 새로 고치면 사라져요.
          </li>
          <li>
            <b>디스코드로 로그인하면</b> 디스코드 계정 번호와 그때의 이름·아이디·프로필 사진 이름, 로그인한 때, 사용완료로 체크한 코드, 내 계정에 넣은 UID 목록, 그리고 일퀘 체크·버전 재화에서 고른 것·직접 적은 계획과 기록(이 브라우저에 저장하던 값 그대로)을 저장해요.
            이메일, 들어가 있는 서버, 메시지는 받지 않고, 디스코드가 준 토큰은 이름을 확인하는 데 한 번 쓰고 버려요. 로그인하면 이 브라우저에 로그인 쿠키가
            90일 동안 남아요(로그인한 브라우저를 알아보는 데만 써요). <a href={`#${game}/account`}>내 계정</a>에서 로그아웃하거나 계정을 지울 수 있고, 계정을 지우면
            이것들이 모두 지워져요. 로그인하지 않으면 아무것도 저장하지 않아요.
          </li>
          <li>
            <b>보스 파티</b>를 쓰면 파티 이름(종합게임은 게임 이름·시간·메모), 넣은 보스·레이드, 누가 이번 주에 가는지와 잡았는지를 저장해요. 파티 이름, 시간·메모, 보스, 파티원의 디스코드
            이름·아이디·프로필 사진은 디스코드로 로그인한 사람 모두에게 보이고, 체크는 그 파티에 참가한 사람에게만 보여요(사진은 디스코드 서버에서 바로 받고, 사진 주소에는 디스코드 계정 번호가 들어 있어요). 파티에서 탈퇴하거나 계정을 지우면 내 체크가 지워지고, 아무도 안 남은 파티는 없어져요. 파티장이 내보낸 사람은 디스코드 계정 번호를 알아보기 어렵게 바꾼 값(SHA-256)으로 적어 두고, 계정을 지워도 그 파티가 없어질 때까지 남아요(다시 들어오지 못하게).
          </li>
          <li>블루 아카이브 모집 기록은 서버에 저장하지 않아요. 운을 계산할 때는 학생 이름 없이 스택 숫자만 보내요.</li>
          <li>실버 팰리스 개막 기록도 서버에 저장하지 않아요. 운을 계산할 때는 캐릭터·동기 이름 없이 횟수만 보내요.</li>
          <li>접속한 IP 주소, 연 주소, 시각이 서버 로그에 잠깐 남아요. 오류를 찾을 때만 봐요.</li>
          <li>서버는 매일 백업하고 최근 14개만 남겨요. 그래서 지운 기록도 백업에는 최대 14일 남았다가 사라져요.</li>
        </ul>
      </section>

      <section className="card privacy-section" aria-labelledby="privacy-delete">
        <h2 id="privacy-delete">저장한 기록 지우기</h2>
        <p>
          남이 지우지 못하게, 계정 주인만 가진 <b>기록 URL</b>로 확인한 뒤 지워요. 운 분석에 붙여넣는 것과 같은 URL이에요(얻는 방법은{' '}
          <a href={`#${target}`}>운 분석</a> 화면에 있어요). 연결해 둔 다른 게임 계정은 게임마다 따로 지워 주세요. 지우면 연결도 풀려요.
        </p>
        <form
          className="privacy-form"
          onSubmit={(event) => {
            event.preventDefault()
            if (!busy) void check()
          }}
        >
          <label className="privacy-field">
            <span>게임</span>
            <select
              value={target}
              disabled={busy}
              onChange={(event) => {
                setTarget(event.target.value as GameSlug)
                setStep({ kind: 'idle' })
              }}
            >
              {GAME_ORDER.map((slug) => (
                <option key={slug} value={slug}>
                  {GUIDES[slug].short}
                </option>
              ))}
            </select>
          </label>
          <label className="privacy-field">
            <span>기록 URL</span>
            <textarea
              rows={3}
              value={url}
              disabled={busy}
              placeholder={guide.urlExample}
              spellCheck={false}
              autoComplete="off"
              onChange={(event) => setUrl(event.target.value)}
            />
          </label>
          <div className="privacy-actions">
            <button type="submit" className="primary" disabled={busy || !url.trim() || step.kind === 'confirm'}>
              확인하고 지우기
            </button>
          </div>
        </form>
        <div className="privacy-status" aria-live="polite">
          {step.kind === 'checking' && <p className="muted">{step.note}</p>}
          {step.kind === 'deleting' && <p className="muted">지우는 중이에요…</p>}
          {step.kind === 'done' && <p className="privacy-done">{step.message}</p>}
          {step.kind === 'error' && (
            <p className="error" role="alert">
              {step.message}
            </p>
          )}
          {step.kind === 'confirm' && (
            <div className="confirm">
              <span>
                {GUIDES[step.job.game].short} UID {step.job.report?.uid}의 저장 기록 {(step.job.saved?.storedRecords ?? 0).toLocaleString()}개를
                모두 지울까요?
              </span>
              <button type="button" className="danger" onClick={() => void remove(step.job)}>
                지우기
              </button>
              <button type="button" className="ghost" onClick={() => setStep({ kind: 'idle' })}>
                취소
              </button>
            </div>
          )}
        </div>
      </section>

      <section className="card privacy-section" aria-labelledby="privacy-backup">
        <h2 id="privacy-backup">이 브라우저 자료 백업</h2>
        <p>
          블루 아카이브 모집 기록·청휘석 계획, 실버 팰리스 개막 기록, 메이플스토리 스타포스 계산·메소 계획과 트릭컬 뽑기 계획에 적은 값, 버전 재화에서 고른 것, 일퀘 체크, 리딤코드 사용완료 표시는 로그인하지 않으면 이 브라우저에만 있어서, 브라우저 자료를 지우거나 기기를 바꾸면 사라져요. 파일로 내보내 두면 다른
          브라우저나 기기에서 가져올 수 있어요. 파일은 서버로 보내지 않아요.
        </p>
        <div className="privacy-actions">
          <button type="button" className="ghost" onClick={exportLocal}>
            파일로 내보내기
          </button>
          <button type="button" className="ghost" onClick={() => fileInput.current?.click()}>
            파일에서 가져오기
          </button>
          <input ref={fileInput} type="file" accept="application/json,.json" hidden aria-label="가져올 백업 파일" onChange={(event) => void pickFile(event)} />
        </div>
        <div className="privacy-status" aria-live="polite">
          {backup.kind === 'exported' && <p className="privacy-done">{backup.name} 파일로 내보냈어요. 내려받은 파일을 잘 보관해 주세요.</p>}
          {backup.kind === 'imported' && (
            <div className="confirm">
              <span className="privacy-done">가져왔어요. 새로 고치면 가져온 자료로 열려요.</span>
              <button type="button" className="ghost" onClick={() => window.location.reload()}>
                새로 고침
              </button>
            </div>
          )}
          {backup.kind === 'error' && (
            <p className="error" role="alert">
              {backup.message}
            </p>
          )}
          {backup.kind === 'confirm' && (
            <div className="confirm">
              <span>
                {backupDateLabel(backup.backup.exportedAt)}에 내보낸 파일이에요 ({describeBackup(backup.backup.data).join(', ')}). 이 브라우저의 워프럭 자료를
                이 파일 내용으로 바꿀까요? 지금 있는 자료는 사라져요.
              </span>
              <button type="button" className="ghost" onClick={() => importLocal(backup.backup)}>
                가져오기
              </button>
              <button type="button" className="ghost" onClick={() => setBackup({ kind: 'idle' })}>
                취소
              </button>
            </div>
          )}
        </div>
      </section>

      <section className="card privacy-section" aria-labelledby="privacy-local">
        <h2 id="privacy-local">이 브라우저에 남은 것 지우기</h2>
        <p>
          고른 게임, 밝게·어둡게 보기, 일퀘 체크, 리딤코드 사용완료 표시, 블루 아카이브 모집 기록과 청휘석 계획, 실버 팰리스 개막 기록, 메이플스토리 스타포스 계산과 메소 계획, 트릭컬 뽑기 계획에 적은 값, 버전 재화에서 고른 것, 운 비교에서 고른 계정, 길티기어 마지막 검색어 같은 것은 이 브라우저에 저장돼요. 디스코드로 로그인해 있으면 그 가운데 일퀘 체크와 계획·기록, 사용완료 표시는 내 계정에도 있어요.
        </p>
        {localCleared === 'done' ? (
          <p className="privacy-done" aria-live="polite">
            이 브라우저에 남은 워프럭 정보를 지웠어요. 새로 고치면 처음 상태로 열려요.
            {auth.user && ' 로그인은 그대로예요: 계정에 저장된 것(사용완료 체크, 일퀘 체크 등)은 다시 받아 와요. 로그아웃은 내 계정에서 해요.'}
          </p>
        ) : localCleared === 'confirm' ? (
          <div className="confirm">
            <span>이 브라우저에 남은 워프럭 정보를 모두 지울까요?</span>
            <button type="button" className="danger" onClick={clearLocal}>
              지우기
            </button>
            <button type="button" className="ghost" onClick={() => setLocalCleared('idle')}>
              취소
            </button>
          </div>
        ) : (
          <button type="button" className="ghost" onClick={() => setLocalCleared('confirm')}>
            이 브라우저에서 지우기
          </button>
        )}
      </section>

      <InstallSection />

      <section className="card privacy-section" aria-labelledby="privacy-ask">
        <h2 id="privacy-ask">문의</h2>
        <p>궁금한 점이나 직접 지워 달라는 요청은 사이트 운영자에게 말해 주세요.</p>
      </section>
    </div>
  )
}
