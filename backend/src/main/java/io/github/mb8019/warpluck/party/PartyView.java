package io.github.mb8019.warpluck.party;

import java.time.Instant;
import java.util.List;

/**
 * 파티 하나. 들어와 있는 사람에게만 준다.
 *
 * @param game    무슨 게임의 파티인지 (화면이 쓰는 이름)
 * @param name    파티 이름. 종합게임(etc)이면 하려는 게임의 이름
 * @param time    종합게임 파티에 적은 시간 (글 그대로). 안 적었으면 null
 * @param memo    종합게임 파티에 적은 메모. 안 적었으면 null
 * @param invite  늘 빈 글. 초대 링크가 있던 때(2027-01-02)에 열어 둔 화면이 이 칸이 없으면 답을 읽지 못한다
 * @param weekEnds  이 게임의 주간 체크가 비워지는 때
 * @param monthEnds 월간 체크가 비워지는 때
 * @param members 들어온 순서. 첫 사람이 파티장이다
 * @param bosses  더한 순서
 */
public record PartyView(String id, String game, String name, String time, String memo, String invite, Instant weekEnds, Instant monthEnds, List<Member> members, List<Boss> bosses) {

    /**
     * @param id       이 파티 안에서만 쓰는 값 (계정 번호가 아니다)
     * @param name     디스코드에서 보이는 이름 (마음대로 바꿀 수 있어 남과 같을 수 있다)
     * @param username 디스코드 아이디 (사람마다 하나뿐이다). 모르면 null
     * @param avatar   프로필 사진 주소. 없으면 null
     * @param me       묻는 사람 자신인지
     */
    public record Member(String id, String name, String username, String avatar, boolean me) {

        /** 디스코드 사진 주소 (주소에 디스코드 계정 번호가 들어간다: 로그인한 사람에게만 준다) */
        static String avatarUrl(String discordId, String avatar) {
            return avatar == null ? null : "https://cdn.discordapp.com/avatars/" + discordId + "/" + avatar + ".png?size=64";
        }
    }

    /**
     * @param period  week 또는 month
     * @param going   이번 주(달)에 가겠다고 체크한 사람의 id
     * @param cleared 이번 주(달)에 잡았는지
     */
    public record Boss(String id, String name, String period, List<String> going, boolean cleared) {
    }
}
