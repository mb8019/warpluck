import { loginHref } from '../account'
import type { Auth } from '../account'
import { AccountPanel, onIntent } from '../panels'

interface Props {
  auth: Auth
  /** 내 계정 화면의 주소 (#게임/account) */
  accountHash: string
  /** 지금 보는 화면의 주소: 로그인하고 나면 여기로 돌아온다 */
  currentHash: string
  /** 지금 내 계정 화면을 보고 있는지 */
  current: boolean
}

/** 디스코드 로고 (단추 안의 그림. 글자가 따로 있어서 화면 낭독기에는 감춘다) */
function DiscordMark() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      <path
        fill="currentColor"
        d="M20.317 4.3698a19.7913 19.7913 0 00-4.8851-1.5152.0741.0741 0 00-.0785.0371c-.211.3753-.4447.8648-.6083 1.2495-1.8447-.2762-3.68-.2762-5.4868 0-.1636-.3933-.4058-.8742-.6177-1.2495a.077.077 0 00-.0785-.037 19.7363 19.7363 0 00-4.8852 1.515.0699.0699 0 00-.0321.0277C.5334 9.0458-.319 13.5799.0992 18.0578a.0824.0824 0 00.0312.0561c2.0528 1.5076 4.0413 2.4228 5.9929 3.0294a.0777.0777 0 00.0842-.0276c.4616-.6304.8731-1.2952 1.226-1.9942a.076.076 0 00-.0416-.1057c-.6528-.2476-1.2743-.5495-1.8722-.8923a.077.077 0 01-.0076-.1277c.1258-.0943.2517-.1923.3718-.2914a.0743.0743 0 01.0776-.0105c3.9278 1.7933 8.18 1.7933 12.0614 0a.0739.0739 0 01.0785.0095c.1202.099.246.1981.3728.2924a.077.077 0 01-.0066.1276 12.2986 12.2986 0 01-1.873.8914.0766.0766 0 00-.0407.1067c.3604.698.7719 1.3628 1.225 1.9932a.076.076 0 00.0842.0286c1.961-.6067 3.9495-1.5219 6.0023-3.0294a.077.077 0 00.0313-.0552c.5004-5.177-.8382-9.6739-3.5485-13.6604a.061.061 0 00-.0312-.0286zM8.02 15.3312c-1.1825 0-2.1569-1.0857-2.1569-2.419 0-1.3332.9555-2.4189 2.157-2.4189 1.2108 0 2.1757 1.0952 2.1568 2.419 0 1.3332-.9555 2.4189-2.1569 2.4189zm7.9748 0c-1.1825 0-2.1569-1.0857-2.1569-2.419 0-1.3332.9554-2.4189 2.1569-2.4189 1.2108 0 2.1757 1.0952 2.1568 2.419 0 1.3332-.946 2.4189-2.1568 2.4189Z"
      />
    </svg>
  )
}

/** 디스코드 로그인을 바로 시작하는 단추인지 (로그인 기능이 켜져 있고 아직 로그인하지 않았을 때). 아니면 내 계정 화면으로 간다 */
const startsLogin = ({ auth }: Props) => auth.enabled && !auth.user

/** 로그인 단추가 가는 곳: 디스코드 로그인을 시작하거나(끝나면 보던 화면으로 돌아온다), 내 계정 화면 */
const loginTarget = (props: Props) => (startsLogin(props) ? loginHref(props.currentHash) : props.accountHash)

/** 내 계정 화면으로 가는 링크면, 손을 댈 때 그 화면의 조각을 받기 시작한다 (잘 열지 않는 화면이라 미리 받아 두지 않는다) */
const intent = (props: Props) => (startsLogin(props) ? {} : onIntent(AccountPanel))

/**
 * 사이드바의 로고 옆 "디스코드로 로그인" 단추. 언제나 같은 자리에 있다 (묻는 동안이나 꺼져 있을 때 자리가 생겼다 없어지지 않게):
 * - 로그인해 있으면 "내 계정"(내 계정 화면으로)
 * - 로그인 기능이 켜져 있으면 누르자마자 디스코드로 가고, 끝나면 보던 화면으로 돌아온다
 * - 서버에 로그인 설정이 아직 없으면(또는 로그인을 모르는 예전 서버면) 내 계정 화면으로 가서 준비 중이라고 알린다
 * 사이드바가 머리글로 접히는 폭에서는 머리글 줄이 늘어나지 않게 로고 그림만 보인다 (이름은 화면 낭독기에 읽히고, 올리면 나온다)
 */
export function LoginButton(props: Props) {
  const { auth, current } = props
  if (auth.user) {
    return (
      <a className="sidebar-login mine" href={loginTarget(props)} title="내 계정" aria-current={current ? 'page' : undefined} {...intent(props)}>
        <DiscordMark />
        <span className="sidebar-login-text">내 계정</span>
      </a>
    )
  }
  return (
    <a className="sidebar-login" href={loginTarget(props)} aria-label="디스코드로 로그인" title="디스코드로 로그인" aria-current={!auth.enabled && current ? 'page' : undefined} {...intent(props)}>
      <DiscordMark />
      <span className="sidebar-login-text">로그인</span>
    </a>
  )
}

/** 머리글에 단추를 둘 자리가 없는 아주 좁은 화면에서 맨 아래 줄에 두는 같은 링크 (보고 있는 화면이 내 계정이면 없다) */
export function LoginFootLink(props: Props) {
  const { auth, current } = props
  if (current) return null
  return (
    <span className="footer-login">
      {' · '}
      <a href={loginTarget(props)} {...intent(props)}>
        {auth.user ? '내 계정' : '디스코드로 로그인'}
      </a>
    </span>
  )
}
