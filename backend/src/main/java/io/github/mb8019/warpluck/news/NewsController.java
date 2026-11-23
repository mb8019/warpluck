package io.github.mb8019.warpluck.news;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 게임별 새 소식 번호 (사이트가 10분마다 받아 브라우저에 적어 둔 번호와 비교한다) */
@RestController
public class NewsController {

    private final NewsService service;

    public NewsController(NewsService service) {
        this.service = service;
    }

    @GetMapping("/api/news")
    public NewsSummary news() {
        return service.summary();
    }
}
