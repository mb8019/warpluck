import { GUIDES } from '../games'
import type { GameInfo, PlayerProfile } from '../types'

interface Props {
  game: GameInfo
  uid: string
  profile: PlayerProfile | null
  hasRecords: boolean
}

/** UID로 찾은 공개 프로필. 저장된 기록이 없으면 어떻게 하면 되는지 함께 알려준다 */
export function ProfileCard({ game, uid, profile, hasRecords }: Props) {
  return (
    <section className="card profile-card" aria-label="UID 프로필">
      <div className="profile-main">
        <p className="eyebrow">
          {game.label} · UID {uid}
        </p>
        {profile ? (
          <>
            <p className="profile-name">{profile.nickname}</p>
            <p className="profile-meta">
              {profile.level !== null && (
                <span>
                  {profile.levelLabel} <b>{profile.level}</b>
                </span>
              )}
              {profile.signature && <span className="muted">“{profile.signature}”</span>}
            </p>
          </>
        ) : (
          <p className="profile-meta muted">
            {GUIDES[game.slug].publicProfile ? '공개 프로필을 불러오지 못했어요.' : `${game.label}는 공개 프로필을 볼 수 없어서 저장된 기록만 보여 드려요.`}
          </p>
        )}
      </div>
      {!hasRecords && (
        <p className="profile-empty">
          이 UID로 저장된 {game.pullTerm} 기록이 아직 없어요. <b>URL로 불러오기</b>로 한 번 분석한 뒤 <b>UID로 저장하기</b>를
          누르면, 다음부터 UID만 넣어도 운 분석을 볼 수 있어요.
        </p>
      )}
    </section>
  )
}
