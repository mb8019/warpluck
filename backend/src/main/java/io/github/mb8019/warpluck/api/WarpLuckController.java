package io.github.mb8019.warpluck.api;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.github.mb8019.warpluck.ai.CommentService;
import io.github.mb8019.warpluck.ai.GeneratedComment;
import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.warp.HoyoWarpClient;
import io.github.mb8019.warpluck.warp.WarpImportParser;
import io.github.mb8019.warpluck.warp.WarpSimulator;
import io.github.mb8019.warpluck.warp.WarpUrl;

@RestController
@RequestMapping("/api")
public class WarpLuckController {

    private final HoyoWarpClient warpClient;
    private final WarpImportParser importParser;
    private final WarpSimulator simulator;
    private final AnalysisService analysisService;
    private final CommentService commentService;
    private final FixedWindowRateLimiter analyzeLimiter;

    public WarpLuckController(
            HoyoWarpClient warpClient,
            WarpImportParser importParser,
            WarpSimulator simulator,
            AnalysisService analysisService,
            CommentService commentService,
            WarpLuckProperties properties) {
        this.warpClient = warpClient;
        this.importParser = importParser;
        this.simulator = simulator;
        this.analysisService = analysisService;
        this.commentService = commentService;
        this.analyzeLimiter = new FixedWindowRateLimiter(properties.hoyo().requestsPerMinute());
    }

    /** 워프 기록 URL로 호요버스 서버에서 기록을 받아 분석한다. URL(authkey)은 저장하지 않는다. */
    @PostMapping("/analyze")
    public AnalysisReport analyze(@Valid @RequestBody AnalyzeRequest request, HttpServletRequest servletRequest) {
        WarpUrl url = warpClient.parseUrl(request.url());
        if (!analyzeLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "기록 불러오기 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        return analysisService.analyze(warpClient.fetchAll(url), request.fullHistory());
    }

    /** 다른 기록 사이트에서 내보낸 UIGF v4 / SRGF JSON 파일을 분석한다. */
    @PostMapping(path = "/analyze/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnalysisReport importFile(
            @RequestPart("file") MultipartFile file,
            @RequestParam(defaultValue = "false") boolean fullHistory) {
        byte[] json;
        try {
            json = file.getBytes();
        } catch (IOException e) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "파일을 읽지 못했어요.", e);
        }
        return analysisService.analyze(AnalysisService.groupByPool(importParser.parse(json)), fullHistory);
    }

    /** 확률 모델로 만든 가상 기록. 게임이 없어도 사이트를 체험할 수 있다. */
    @GetMapping("/demo")
    public AnalysisReport demo(@RequestParam(required = false) Long seed) {
        long actualSeed = seed != null ? seed : ThreadLocalRandom.current().nextLong();
        return analysisService.analyze(simulator.simulate(actualSeed), true);
    }

    @PostMapping("/comment")
    public GeneratedComment comment(@Valid @RequestBody LuckSummary summary, HttpServletRequest request) {
        return commentService.comment(summary, request.getRemoteAddr());
    }
}
