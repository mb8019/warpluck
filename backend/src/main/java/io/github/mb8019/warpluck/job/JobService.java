package io.github.mb8019.warpluck.job;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.config.UserFacingException;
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

    private final HoyoGachaClient client;
    private final AnalysisService analysisService;
    private final GachaRecordStore store;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** 기록 수 기준으로 무게를 재서, 큰 계정이 많이 몰려도 메모리를 일정 이상 쓰지 않는다 */
    private final Cache<String, AnalysisJob> jobs = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(30))
            .maximumWeight(MAX_CACHED_RECORDS)
            .weigher((String id, AnalysisJob job) -> 1 + job.records.size())
            .build();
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
        return job.view();
    }

    private void run(AnalysisJob job, GachaUrl url) {
        try {
            List<GachaRecord> records = client.fetchAll(job.game, url, progress -> job.progress = progress);
            String uid = records.stream().map(GachaRecord::uid).filter(Objects::nonNull).findFirst().orElse(null);
            List<GachaRecord> analyzed = records;
            Set<String> gapIds = Set.of();
            boolean fullHistory = job.fullHistory;
            if (uid != null) {
                // 이미 저장한 계정이면 새 기록을 추가하고, 보관 기간보다 오래된 기록까지 합쳐서 분석한다
                Optional<SaveResult> merged = store.mergeIfSaved(job.game, uid, records, job.fullHistory);
                if (merged.isPresent()) {
                    StoredHistory history = store.load(job.game, uid);
                    analyzed = history.records();
                    gapIds = history.gapIds();
                    fullHistory = merged.get().fullHistory();
                    job.saved = new JobView.Saved(Instant.now(), analyzed.size(), merged.get().addedRecords());
                }
            }
            // 저장할 때는 이번에 받은 기록만 있으면 된다 (저장된 기록 전체를 30분 동안 들고 있지 않는다)
            job.records = records;
            job.uid = uid;
            job.report = analysisService.analyze(job.game, analyzed, fullHistory, gapIds);
            job.status = JobStatus.DONE;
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
            // 기록 수에 맞춰 캐시 무게를 다시 잰다
            jobs.put(job.id, job);
        }
    }

    public JobView get(String id) {
        return find(id).view();
    }

    /** 받아온 기록을 UID로 저장한다. 이후에는 UID만 입력해도 결과를 볼 수 있다 */
    public JobView save(String id) {
        AnalysisJob job = findDone(id);
        SaveResult result = store.save(job.game, job.uid, job.records, job.fullHistory);
        int stored = store.findPlayer(job.game, job.uid).map(StoredPlayer::recordCount).orElse(0);
        job.saved = new JobView.Saved(Instant.now(), stored, result.addedRecords());
        return job.view();
    }

    /** 저장한 기록을 지운다. 같은 계정의 authkey로 기록을 받아온 작업에서만 지울 수 있다 */
    public JobView deleteSaved(String id) {
        AnalysisJob job = findDone(id);
        store.delete(job.game, job.uid);
        job.saved = null;
        return job.view();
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
