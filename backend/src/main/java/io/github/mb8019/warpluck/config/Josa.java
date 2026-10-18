package io.github.mb8019.warpluck.config;

/** 게임마다 용어가 달라서(기원/워프, 5성/S급) 앞 글자 받침에 맞춰 조사를 붙인다 */
public final class Josa {

    private Josa() {
    }

    /** 은/는 */
    public static String topic(String word) {
        return word + (hasFinalConsonant(word) ? "은" : "는");
    }

    /** 이/가 */
    public static String subject(String word) {
        return word + (hasFinalConsonant(word) ? "이" : "가");
    }

    /** 을/를 */
    public static String object(String word) {
        return word + (hasFinalConsonant(word) ? "을" : "를");
    }

    static boolean hasFinalConsonant(String word) {
        char last = word.strip().charAt(word.strip().length() - 1);
        if (last >= '가' && last <= '힣') {
            return (last - '가') % 28 != 0;
        }
        // 한글이 아니면 읽는 소리로: 숫자·영문 끝은 받침이 있는 경우가 많은 것만 처리
        return "013678LMNRlmnr".indexOf(last) >= 0;
    }
}
