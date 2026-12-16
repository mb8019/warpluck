import type { LoginResult } from '../account'

interface Props {
  result: LoginResult
  /** 서버에 물어본 결과 정말 로그인해 있는지 */
  signedIn: boolean
  name: string | null
  onClose: () => void
}

const FAILED: Record<Exclude<LoginResult, 'ok'>, string> = {
  cancelled: '디스코드 로그인을 취소했어요.',
  expired: '로그인 시간이 지났거나 다른 브라우저에서 시작한 로그인이에요. 다시 로그인해 주세요.',
  failed: '디스코드에서 로그인 정보를 받지 못했어요. 잠시 후 다시 시도해 주세요.',
  busy: '로그인 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.',
  off: '디스코드 로그인은 아직 준비 중이에요.',
}

/** 디스코드에서 돌아온 뒤 화면 맨 위에 한 번 보이는 안내 */
export function LoginNotice({ result, signedIn, name, onClose }: Props) {
  // 서버는 로그인시켰는데 이 브라우저가 쿠키를 받지 않은 경우를 따로 알린다
  const ok = result === 'ok' && signedIn
  const text = ok
    ? `디스코드${name ? ` ${name} 님으로` : '로'} 로그인했어요. 사용완료 체크와 일퀘 체크, 적어 둔 계획·기록, 저장하는 UID가 계정에 저장돼요.`
    : result === 'ok'
      ? '로그인했지만 이 브라우저가 로그인 쿠키를 받지 않았어요. 쿠키를 막아 두었는지 확인해 주세요.'
      : FAILED[result]
  return (
    <div className={ok ? 'card login-notice' : 'card login-notice error'} role={ok ? 'status' : 'alert'}>
      <p>{text}</p>
      <button type="button" className="ghost" onClick={onClose}>
        닫기
      </button>
    </div>
  )
}
