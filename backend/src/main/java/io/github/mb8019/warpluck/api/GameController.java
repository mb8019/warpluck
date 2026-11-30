package io.github.mb8019.warpluck.api;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Value;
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
import io.github.mb8019.warpluck.analysis.PoolReport;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.gacha.GachaImportParser;
import io.github.mb8019.warpluck.gacha.GachaSimulator;
import io.github.mb8019.warpluck.gacha.GachaClients;
import io.github.mb8019.warpluck.gacha.GachaLink;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.job.JobService;
import io.github.mb8019.warpluck.job.JobView;
import io.github.mb8019.warpluck.profile.EnkaClient;
import io.github.mb8019.warpluck.profile.PlayerProfile;
import io.github.mb8019.warpluck.store.GachaRecordStore;
import io.github.mb8019.warpluck.store.SavedReports;
import io.github.mb8019.warpluck.store.StoredPlayer;

@RestController
@RequestMapping("/api/games")
public class GameController {

    private static final int UID_LOOKUPS_PER_MINUTE = 30;
    /** 운 비교 목록에 보여 주는 계정 수(최근에 저장한 것부터)와 한 번에 비교하는 계정 수 */
    private static final int MAX_LISTED = 1000;
    private static final int MAX_COMPARED = 8;
    /** 운 비교 목록은 화면을 열 때 한 번 받는다. 비교는 계정마다 저장된 기록을 분석하므로 계정 수만큼 센다 */
    private static final int LISTS_PER_MINUTE = 60;
    private static final int COMPARED_PER_MINUTE = 60;
    /** 파일 분석은 서버에서만 계산하므로 큰 파일을 연달아 보내 서버를 느리게 만들지 못하게 한다 */
    private static final int IMPORTS_PER_MINUTE = 10;

    private final GachaClients client;
    private final GachaImportParser importParser;
    private final GachaSimulator simulator;
    private final AnalysisService analysisService;
    private final JobService jobService;
    private final GachaRecordStore store;
    private final SavedReports savedReports;
    private final EnkaClient enka;
    private final FixedWindowRateLimiter analyzeLimiter;
    private final FixedWindowRateLimiter uidLimiter = new FixedWindowRateLimiter(UID_LOOKUPS_PER_MINUTE);
    /**
     * 저장된 기록이 없는 UID를 묻는 횟수. 운 비교 목록의 가린 UID(가운데 몇 자리만 가린다)에 맞는 번호를 하나씩 넣어 보며
     * UID 전체를 알아내는 것을 어렵게 한다. 보통 쓰임(친구 UID 몇 개 보기)에는 닿지 않는 값이다
     */
    private final FixedWindowRateLimiter missLimiter;
    private final FixedWindowRateLimiter listLimiter = new FixedWindowRateLimiter(LISTS_PER_MINUTE);
    private final FixedWindowRateLimiter compareLimiter = new FixedWindowRateLimiter(COMPARED_PER_MINUTE);
    private final FixedWindowRateLimiter importLimiter = new FixedWindowRateLimiter(IMPORTS_PER_MINUTE);

    public GameController(
            GachaClients client,
            GachaImportParser importParser,
            GachaSimulator simulator,
            AnalysisService analysisService,
            JobService jobService,
            GachaRecordStore store,
            SavedReports savedReports,
            EnkaClient enka,
            WarpLuckProperties properties,
            @Value("${warpluck.uid-misses-per-hour:60}") int uidMissesPerHour) {
        this.client = client;
        this.importParser = importParser;
        this.simulator = simulator;
        this.analysisService = analysisService;
        this.jobService = jobService;
        this.store = store;
        this.savedReports = savedReports;
        this.enka = enka;
        this.analyzeLimiter = new FixedWindowRateLimiter(properties.hoyo().requestsPerMinute());
        this.missLimiter = new FixedWindowRateLimiter(uidMissesPerHour, Duration.ofHours(1));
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
        GachaLink url = client.parseUrl(game, request.url());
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
        if (!JobService.UID.matcher(trimmed).matches()) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "UID는 숫자 6~12자리예요.");
        }
        if (!uidLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "UID 조회가 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        Optional<StoredPlayer> player = store.findPlayer(game, trimmed);
        if (player.isEmpty() && !missLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "저장된 기록이 없는 UID를 너무 많이 조회했어요. 한 시간 뒤에 다시 시도해 주세요.");
        }
        PlayerProfile profile = enka.profile(game, trimmed).orElse(null);
        if (player.isEmpty()) {
            if (profile == null) {
                throw new UserFacingException(HttpStatus.NOT_FOUND,
                        "저장된 %s 기록이 없는 UID예요. 기록 URL로 한 번 불러온 뒤 \"UID로 저장\"을 누르면 다음부터 UID로 볼 수 있어요."
                                .formatted(game.label()));
            }
            return new PlayerView(profile, null, null, 0, List.of());
        }
        AnalysisReport report = savedReports.report(player.get());
        return new PlayerView(profile, report, player.get().updatedAt(), player.get().recordCount(), store.linked(game, trimmed));
    }

    /**
     * 운 비교 목록: UID로 저장한 계정들 (주인이 목록에서 내린 계정은 뺀다). UID는 가려서 내보내고,
     * 비교를 청할 때는 UID 대신 무작위 이름(key)을 쓴다
     */
    @GetMapping("/{game}/players")
    public ComparePlayers players(@PathVariable("game") String slug, HttpServletRequest servletRequest) {
        Game game = game(slug);
        if (!listLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "조회가 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        return new ComparePlayers(store.listed(game, MAX_LISTED).stream()
                .map(player -> new ComparePlayers.Entry(player.key(), AnalysisService.maskUid(player.uid()), player.memo(), player.updatedAt(), player.createdAt()))
                .toList());
    }

    /**
     * 운 비교 목록에서 고른 계정들의 운을 나란히 본다. 계정은 목록의 무작위 이름(key)으로만 청한다:
     * 목록에서 내린 계정은 비교에 나오지 않는다
     */
    @PostMapping("/{game}/compare")
    public CompareView compare(@PathVariable("game") String slug, @Valid @RequestBody CompareRequest request, HttpServletRequest servletRequest) {
        Game game = game(slug);
        List<String> keys = request.keys() == null ? List.of() : request.keys().stream().distinct().toList();
        if (keys.isEmpty() || keys.size() > MAX_COMPARED) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "비교할 계정을 1개에서 %d개까지 골라 주세요.".formatted(MAX_COMPARED));
        }
        if (!compareLimiter.tryAcquire(servletRequest.getRemoteAddr(), keys.size())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "비교를 너무 많이 했어요. 1분 뒤에 다시 시도해 주세요.");
        }
        // 그사이 목록에서 내렸거나 지운 계정은 말없이 뺀다
        return new CompareView(keys.stream()
                .flatMap(key -> store.listedByKey(game, key).stream())
                .flatMap(listed -> compared(game, listed.uid(), listed.key(), listed.memo()).stream())
                .toList());
    }

    private Optional<CompareView.Player> compared(Game game, String uid, String key, String memo) {
        return store.findPlayer(game, uid).map(player -> {
            AnalysisReport report = savedReports.report(player);
            int played = 0;
            int won = 0;
            for (PoolReport pool : report.pools()) {
                if (pool.fiftyFifty() != null) {
                    played += pool.fiftyFifty().played();
                    won += pool.fiftyFifty().won();
                }
            }
            List<CompareView.Pool> pools = report.pools().stream()
                    .filter(pool -> pool.totalPulls() > 0)
                    .map(pool -> new CompareView.Pool(pool.banner(), pool.label(), pool.totalPulls(), pool.fiveStars().size(),
                            pool.luck() == null ? null : pool.luck().topPercent()))
                    .toList();
            return new CompareView.Player(key, AnalysisService.maskUid(uid), memo, player.updatedAt(), report.recordCount(), report.fullHistory(),
                    report.overall(), played == 0 ? null : new CompareView.Duels(played, won), pools);
        });
    }

    private static Game game(String slug) {
        return Game.fromSlug(slug).orElseThrow(() -> new UserFacingException(HttpStatus.NOT_FOUND, "지원하지 않는 게임이에요."));
    }
}
