package io.github.mb8019.warpluck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.UserFacingException;

class MemoTest {

    @Test
    void keepsAShortLineAsItIs() {
        assertThat(Memo.clean("민수 본계")).isEqualTo("민수 본계");
        assertThat(Memo.clean("부계정 (북미) ★")).isEqualTo("부계정 (북미) ★");
        assertThat(Memo.clean("<b>굵게</b> & \"따옴표\"")).isEqualTo("<b>굵게</b> & \"따옴표\"");
    }

    @Test
    void emptyOrBlankIsNoMemo() {
        assertThat(Memo.clean(null)).isNull();
        assertThat(Memo.clean("")).isNull();
        assertThat(Memo.clean("  \t\n ")).isNull();
        assertThat(Memo.clean("​‮")).isNull();
    }

    @Test
    void turnsLineBreaksIntoSpacesAndDropsInvisibleCharacters() {
        assertThat(Memo.clean("  민수\n본계\t\t(주말만)  ")).isEqualTo("민수 본계 (주말만)");
        // 글 방향을 뒤집는 문자, 폭 없는 공백, 제어 문자는 뺀다 (목록에서 다른 글처럼 보이게 꾸미지 못하게)
        assertThat(Memo.clean("민‮수​본\u0000계\u0007")).isEqualTo("민수본계");
        assertThat(Memo.clean("전각　공백")).isEqualTo("전각 공백");
    }

    @Test
    void countsCharactersNotBytesAndRefusesLongerOnes() {
        String thirty = "가".repeat(Memo.MAX_LENGTH);
        assertThat(Memo.clean(thirty)).isEqualTo(thirty);
        // 이모지는 한 글자로 센다
        String emoji = "🎉".repeat(Memo.MAX_LENGTH);
        assertThat(Memo.clean(emoji)).isEqualTo(emoji);
        assertThatThrownBy(() -> Memo.clean(thirty + "나"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("30자까지");
        // 다듬고 나서 센다: 앞뒤 공백은 길이에 들지 않는다
        assertThat(Memo.clean("   " + thirty + "   ")).isEqualTo(thirty);
    }

    @Test
    void keepsEmojiJoinedTogetherButNotAMemoWithNothingToSee() {
        // 가족·직업·깃발 이모지는 잇는 문자(ZWJ)로 붙어 있다: 빼면 낱개 이모지로 풀린다
        assertThat(Memo.clean("👨\u200D👩\u200D👧 가족")).isEqualTo("👨\u200D👩\u200D👧 가족");
        assertThat(Memo.clean("👩\u200D💻 부계정")).isEqualTo("👩\u200D💻 부계정");
        assertThat(Memo.clean("❤\uFE0F")).isEqualTo("❤\uFE0F");
        // 보이는 글자가 하나도 없으면 메모 없음: 잇는 문자만, 빈칸으로 보이는 한글 채움 문자만, 붙는 표시만
        assertThat(Memo.clean("\u200D\u200D")).isNull();
        assertThat(Memo.clean("\u3164\u3164")).isNull();
        assertThat(Memo.clean(" \u115F \u1160 \uFFA0 ")).isNull();
        assertThat(Memo.clean("\u0301\uFE0F")).isNull();
        assertThat(Memo.clean("민수\u3164본계")).isEqualTo("민수 본계");
    }
}
