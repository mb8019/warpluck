package io.github.mb8019.warpluck.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.gacha.GachaImportParser;
import io.github.mb8019.warpluck.gacha.GachaSimulator;
import io.github.mb8019.warpluck.gacha.GachaUrl;
import io.github.mb8019.warpluck.gacha.HoyoGachaClient;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.job.JobService;
import io.github.mb8019.warpluck.job.JobView;
import io.github.mb8019.warpluck.profile.EnkaClient;
import io.github.mb8019.warpluck.profile.PlayerProfile;
import io.github.mb8019.warpluck.store.GachaRecordStore;
import io.github.mb8019.warpluck.store.StoredHistory;
import io.github.mb8019.warpluck.store.StoredPlayer;

@RestController
@RequestMapping("/api/games")
public class GameController {

    private static final Pattern UID = Pattern.compile("\\d{6,12}");
    private static final int UID_LOOKUPS_PER_MINUTE = 30;
    /** 파일 분석은 서버에서만 계산하므로 큰 파일을 연달아 보내 서버를 느리게 만들지 못하게 한다 */
    private static final int IMPORTS_PER_MINUTE = 10;

    private final HoyoGachaClient client;
    private final GachaImportParser importParser;
    private final GachaSimulator simulator;
    private final AnalysisService analysisService;
    private final JobService jobService;
    private final GachaRecordStore store;
    private final EnkaClient enka;
    private final FixedWindowRateLimiter analyzeLimiter;
    private final FixedWindowRateLimiter uidLimiter = new FixedWindowRateLimiter(UID_LOOKUPS_PER_MINUTE);
    private final FixedWindowRateLimiter importLimiter = new FixedWindowRateLimiter(IMPORTS_PER_MINUTE);

    public GameController(
            HoyoGachaClient client,
            GachaImportParser importParser,
            GachaSimulator simulator,
            AnalysisService analysisService,
            JobService jobService,
            GachaRecordStore store,
            EnkaClient enka,
            WarpLuckProperties properties) {
        this.client = client;
        this.importParser = importParser;
        this.simulator = simulator;
        this.analysisService = analysisService;
        this.jobService = jobService;
        this.store = store;
        this.enka = enka;
        this.analyzeLimiter = new FixedWindowRateLimiter(properties.hoyo().requestsPerMinute());
    }

    @GetMapping
    public List<GameCatalog> games() {
        return GameCatalog.all();
    }

    /**
     * 기록 URL로 호요버스 서버에서 기록을 받아 분석하는 작업을 시작한다. 진행 상황과 결과는 /api/jobs/{id}로 본다.
     * URL(authkey)은 저장하지 않는다.
     */
    @PostMapping("/{game}/analyze")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobView analyze(@PathVariable("game") String slug, @Valid @RequestBody AnalyzeRequest request,
            HttpServletRequest servletRequest) {
        Game game = game(slug);
        GachaUrl url = client.parseUrl(game, request.url());
        if (!analyzeLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "기록 불러오기 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        return jobService.start(game, url, request.fullHistory());
    }

    /** 다른 기록 사이트에서 내보낸 파일을 분석한다. 파일은 UID를 위조할 수 있어서 저장하지 않는다. */
    @PostMapping(path = "/{game}/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnalysisReport importFile(
            @PathVariable("game") String slug,
            @RequestPart("file") MultipartFile file,
            @RequestParam(defaultValue = "false") boolean fullHistory,
            HttpServletRequest servletRequest) {
        Game game = game(slug);
        if (!importLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "파일 분석 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        byte[] json;
        try {
            json = file.getBytes();
        } catch (IOException e) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "파일을 읽지 못했어요.", e);
        }
        return analysisService.analyze(game, importParser.parse(game, json), fullHistory);
    }

    /** 확률 모델로 만든 가상 기록. 게임이 없어도 사이트를 체험할 수 있다. */
    @GetMapping("/{game}/demo")
    public AnalysisReport demo(@PathVariable("game") String slug, @RequestParam(required = false) Long seed) {
        Game game = game(slug);
        long actualSeed = seed != null ? seed : ThreadLocalRandom.current().nextLong();
        return analysisService.analyze(game, simulator.simulate(game, actualSeed), true);
    }

    /**
     * UID로 공개 프로필과 저장된 기록의 분석을 본다. 호요버스는 UID만으로 뽑기 기록을 주지 않아서,
     * 분석은 기록 URL로 한 번 불러온 뒤 "UID로 저장"한 계정만 할 수 있다.
     */
    @GetMapping("/{game}/players/{uid}")
    public PlayerView player(@PathVariable("game") String slug, @PathVariable String uid, HttpServletRequest servletRequest) {
        Game game = game(slug);
        String trimmed = uid.strip();
        if (!UID.matcher(trimmed).matches()) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "UID는 숫자 6~12자리예요.");
        }
        if (!uidLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "UID 조회가 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        PlayerProfile profile = enka.profile(game, trimmed).orElse(null);
        Optional<StoredPlayer> player = store.findPlayer(game, trimmed);
        if (player.isEmpty()) {
            if (profile == null) {
                throw new UserFacingException(HttpStatus.NOT_FOUND,
                        "저장된 %s 기록이 없는 UID예요. 기록 URL로 한 번 불러온 뒤 \"UID로 저장\"을 누르면 다음부터 UID로 볼 수 있어요."
                                .formatted(game.label()));
            }
            return new PlayerView(profile, null, null, 0);
        }
        StoredHistory history = store.load(game, trimmed);
        AnalysisReport report = analysisService.analyze(game, history.records(), player.get().fullHistory(), history.gapIds());
        return new PlayerView(profile, report, player.get().updatedAt(), player.get().recordCount());
    }

    private static Game game(String slug) {
        return Game.fromSlug(slug).orElseThrow(() -> new UserFacingException(HttpStatus.NOT_FOUND, "지원하지 않는 게임이에요."));
    }
}
