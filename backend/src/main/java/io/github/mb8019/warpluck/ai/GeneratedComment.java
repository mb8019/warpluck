package io.github.mb8019.warpluck.ai;

/**
 * @param source claude(모델 응답), template(API 키 없음), fallback(API 오류로 템플릿 대체)
 */
public record GeneratedComment(String text, String source) {

    public static final String CLAUDE = "claude";
    public static final String TEMPLATE = "template";
    public static final String FALLBACK = "fallback";
}
