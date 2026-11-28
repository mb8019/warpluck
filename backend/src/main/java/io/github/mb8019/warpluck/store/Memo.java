package io.github.mb8019.warpluck.store;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 저장한 UID에 붙이는 메모. 운 비교 목록에서 누구에게나 보이는 글이라 짧은 한 줄만 받는다 */
public final class Memo {

    /** 글자 수 상한 (이모지처럼 두 칸을 쓰는 글자도 한 글자로 센다) */
    public static final int MAX_LENGTH = 30;

    private Memo() {
    }

    /** 이모지를 이어 붙이는 문자 (가족·직업·깃발 이모지에 들어 있다). 빼면 이모지가 낱개로 풀린다 */
    private static final int ZERO_WIDTH_JOINER = 0x200D;

    /**
     * 받은 메모를 저장할 모양으로 다듬는다: 줄바꿈·탭 같은 제어 문자와 보이지 않는 방향 표시 문자를 빼고, 이어진 공백을 하나로 줄인다.
     * 빈칸처럼 보이는 한글 채움 문자도 공백으로 본다. 보이는 글자가 하나도 없으면 null. 너무 길면 거절한다 (말없이 자르지 않는다)
     */
    public static String clean(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder kept = new StringBuilder();
        raw.codePoints().forEach(point -> {
            int type = Character.getType(point);
            if (Character.isWhitespace(point) || Character.isSpaceChar(point) || isBlankLetter(point)) {
                kept.append(' ');
            } else if (point == ZERO_WIDTH_JOINER || (type != Character.CONTROL && type != Character.FORMAT && type != Character.SURROGATE
                    && type != Character.PRIVATE_USE && type != Character.UNASSIGNED)) {
                kept.appendCodePoint(point);
            }
        });
        String memo = kept.toString().strip().replaceAll(" {2,}", " ");
        if (memo.codePoints().noneMatch(Memo::isVisible)) {
            return null;
        }
        if (memo.codePointCount(0, memo.length()) > MAX_LENGTH) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "메모는 %d자까지 적을 수 있어요.".formatted(MAX_LENGTH));
        }
        return memo;
    }

    /** 글자로 분류되지만 빈칸으로 보이는 한글 채움 문자 */
    private static boolean isBlankLetter(int point) {
        return point == 0x3164 || point == 0x115F || point == 0x1160 || point == 0xFFA0;
    }

    /** 혼자서도 눈에 보이는 글자인지 (공백, 잇는 문자, 다른 글자에 붙는 표시는 아니다) */
    private static boolean isVisible(int point) {
        int type = Character.getType(point);
        return point != ' ' && point != ZERO_WIDTH_JOINER && type != Character.NON_SPACING_MARK && type != Character.ENCLOSING_MARK
                && type != Character.COMBINING_SPACING_MARK;
    }
}
