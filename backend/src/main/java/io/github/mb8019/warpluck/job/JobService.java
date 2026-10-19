package io.github.mb8019.warpluck.job;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.gacha.FetchResult;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.gacha.GachaUrl;
import io.github.mb8019.warpluck.gacha.HoyoGachaClient;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.store.GachaRecordStore;
import io.github.mb8019.warpluck.store.SaveResult;
import io.github.mb8019.warpluck.store.StoredHistory;
import io.github.mb8019.warpluck.store.StoredPlayer;

/**
 * URL 분석을 백그라운드에서 돌리고 진행 상황을 조회할 수 있게 한다.
 * 결과는 30분 동안 보관해서, 그 사이에 "UID로 저장"을 누르면 기록을 다시 받지 않고 저장한다.
 */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);
    static final int MAX_CACHED_RECORDS = 300_000;
    static final int MAX_RUNNING_JOBS = 32;
    /** 작업 캐시 무게 상한: 작업 하나는 10 + 결과에 든 기록 목록(history) 건수 (기록 목록 한 건은 약 200바이트) */
    static final long MAX_CACHED_JOB_WEIGHT = 300_000;
    private static final Duration KEEP = Duration.ofMinutes(30);
    /** 저장할 수 있는 UID (GameController의 UID 조회와 같은 규칙) */
    public static final Pattern UID = Pattern.compile("\\d{6,12}");

    private final HoyoGachaClient client;
    private final AnalysisService analysisService;
    private final GachaRecordStore store;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /**
     * 작업 상태와 결과. 결과에 기록 목록이 들어서 계정마다 크기가 수백 배 달라지므로 개수가 아니라 무게로 제한한다.
     * 무게는 넣을 때 정해지므로, 결과가 나오면 다시 넣어서 무게를 고친다
     */
    private final Cache<String, AnalysisJob> jobs = Caffeine.newBuilder()
            .expireAfterWrite(KEEP)
            .maximumWeight(MAX_CACHED_JOB_WEIGHT)
            .weigher((String id, AnalysisJob job) -> job.weight())
            .build();
    /** 저장용 기록 (무거움): 큰 계정이 많이 몰리면 먼저 끝난 작업의 기록부터 버린다 */
    private final RecordHolder records = new RecordHolder(MAX_CACHED_RECORDS, KEEP, Clock.systemUTC());
    /** 동시에 호요버스에서 기록을 받는 작업 수 */
    private final Semaphore running = new Semaphore(MAX_RUNNING_JOBS);

    public JobService(HoyoGachaClient client, AnalysisService analysisService, GachaRecordStore store) {
        this.client = client;
        this.analysisService = analysisService;
        this.store = store;
    }

    public JobView start(Game game, GachaUrl url, boolean fullHistory) {
        if (!running.tryAcquire()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금 기록을 불러오는 사람이 많아요. 잠시 후 다시 시도해 주세요.");
        }
        AnalysisJob job = new AnalysisJob(UUID.randomUUID().toString(), game, fullHistory);
        jobs.put(job.id, job);
        try {
            executor.submit(() -> run(job, url));
        } catch (RuntimeException e) {
            running.release();
            throw e;
        }
        return view(job);
    }

    private void run(AnalysisJob job, GachaUrl url) {
        try {
            FetchResult fetched = client.fetchAll(job.game, url, progress -> job.progress = progress);
            List<GachaRecord> fetchedRecords = fetched.records();
            String uid = uidOf(fetchedRecords);
            job.truncated = fetched.truncated();
            // 최대 페이지 수에 걸려 오래된 기록을 다 못 받았으면 첫 뽑기부터 있다고 볼 수 없다
            boolean fullHistory = job.fullHistory && !fetched.truncated();
            List<GachaRecord> analyzed = fetchedRecords;
            Set<String> gapIds = Set.of();
            JobView.Saved saved = null;
            if (uid != null) {
                // 이미 저장한 계정이면 새 기록을 추가하고, 보관 기간보다 오래된 기록까지 합쳐서 분석한다
                Optional<SaveResult> merged = store.mergeIfSaved(job.game, uid, fetchedRecords, fullHistory);
                if (merged.isPresent()) {
                    StoredHistory history = store.load(job.game, uid);
                    analyzed = history.records();
                    gapIds = history.gapIds();
                    fullHistory = merged.get().fullHistory();
                    saved = new JobView.Saved(Instant.now(), analyzed.size(), merged.get().addedRecords());
                }
                // 저장할 때는 이번에 받은 기록만 있으면 된다 (저장된 기록 전체를 30분 동안 들고 있지 않는다)
                records.put(job.id, fetchedRecords);
            }
            job.uid = uid;
            job.report = analysisService.analyze(job.game, analyzed, fullHistory, gapIds);
            // 결과와 저장 정보는 함께 보여야 한다 (진행 중인데 저장됐다고 보이지 않게)
            job.saved = saved;
            job.status = JobStatus.DONE;
            // 결과가 붙어 무거워졌으니 무게를 다시 잰다 (그사이 만료·밀려났으면 되살리지 않는다)
            jobs.asMap().replace(job.id, job);
        } catch (UserFacingException e) {
            job.error = new JobView.JobError(e.status().value(), e.getMessage());
            job.status = JobStatus.FAILED;
        } catch (RuntimeException e) {
            // 메시지에는 요청 URL(authkey)이 들어 있을 수 있어서 예외 종류와 위치만 남긴다
            log.error("analysis job failed: {} at {}", e.getClass().getName(),
                    e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "unknown");
            job.error = new JobView.JobError(500, "분석 중에 문제가 생겼어요. 잠시 후 다시 시도해 주세요.");
            job.status = JobStatus.FAILED;
        } finally {
            running.release();
        }
    }

    /**
     * 한 authkey로 받은 기록은 한 계정 것이어야 한다. 섞여 있으면 분석하지 않고,
     * UID 형식이 아니면 분석만 하고 저장은 못 하게 한다 (UID로 다시 볼 수 없는 키로 저장되지 않게).
     */
    private static String uidOf(List<GachaRecord> fetched) {
        Set<String> uids = new LinkedHashSet<>();
        for (GachaRecord record : fetched) {
            if (record.uid() != null && !record.uid().isBlank()) {
                uids.add(record.uid().strip());
            }
        }
        if (uids.size() > 1) {
            throw new UserFacingException(HttpStatus.BAD_GATEWAY, "기록에 여러 계정이 섞여 있어요. URL을 다시 뽑아 주세요.");
        }
        return uids.stream().filter(uid -> UID.matcher(uid).matches()).findFirst().orElse(null);
    }

    public JobView get(String id) {
        return view(find(id));
    }

    /** 받아온 기록을 UID로 저장한다. 이후에는 UID만 입력해도 결과를 볼 수 있다 */
    public JobView save(String id) {
        AnalysisJob job = findDone(id);
        List<GachaRecord> held = records.get(id).orElseThrow(() -> new UserFacingException(HttpStatus.CONFLICT,
                "저장할 수 있는 시간이 지났어요. 기록 URL로 다시 불러온 뒤 저장해 주세요."));
        SaveResult result = store.save(job.game, job.uid, held, job.fullHistory && !job.truncated);
        int stored = store.findPlayer(job.game, job.uid).map(StoredPlayer::recordCount).orElse(0);
        job.saved = new JobView.Saved(Instant.now(), stored, result.addedRecords());
        return view(job);
    }

    /** 저장한 기록을 지운다. 같은 계정의 authkey로 기록을 받아온 작업에서만 지울 수 있다 */
    public JobView deleteSaved(String id) {
        AnalysisJob job = findDone(id);
        store.delete(job.game, job.uid);
        job.saved = null;
        return view(job);
    }

    private JobView view(AnalysisJob job) {
        return job.view(records.contains(job.id));
    }

    private AnalysisJob find(String id) {
        AnalysisJob job = jobs.getIfPresent(id);
        if (job == null) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, "분석 작업을 찾지 못했어요. 30분이 지나면 결과가 사라지니 다시 불러와 주세요.");
        }
        return job;
    }

    private AnalysisJob findDone(String id) {
        AnalysisJob job = find(id);
        if (job.status != JobStatus.DONE || job.uid == null) {
            throw new UserFacingException(HttpStatus.CONFLICT, "저장할 수 있는 결과가 아니에요.");
        }
        return job;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
