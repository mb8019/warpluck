package io.github.mb8019.warpluck.api;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.job.JobService;
import io.github.mb8019.warpluck.job.JobView;
import io.github.mb8019.warpluck.store.Memo;
import io.github.mb8019.warpluck.store.PlayerListing;

/** 작업 id는 요청한 사람만 아는 무작위 값이라, 이 id가 있어야 결과 조회·저장·삭제·연결을 할 수 있다 */
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping("/{id}")
    public JobView get(@PathVariable String id) {
        return jobService.get(id);
    }

    /** 받아온 기록을 UID로 저장한다. 이후에는 UID만 입력해도 결과를 볼 수 있고, 불러올 때마다 새 기록이 쌓인다 */
    @PostMapping("/{id}/save")
    public JobView save(@PathVariable String id, @Valid @RequestBody(required = false) ListingRequest listing) {
        // 본문 없이 저장하면(여러 게임을 한꺼번에 저장할 때) 메모 없이 저장한다. 저장한 계정은 목록에 올라간다
        return jobService.save(id, listing == null ? null : new PlayerListing(listing.listed(), Memo.clean(listing.memo()), null));
    }

    /** 저장한 계정을 운 비교 목록에 올리거나 내리고, 목록에서 UID 아래에 보일 메모를 바꾼다 */
    @PutMapping("/{id}/listing")
    public JobView listing(@PathVariable String id, @Valid @RequestBody ListingRequest listing) {
        return jobService.listing(id, listing.listed(), Memo.clean(listing.memo()));
    }

    @DeleteMapping("/{id}/saved")
    public JobView deleteSaved(@PathVariable String id) {
        return jobService.deleteSaved(id);
    }

    /** 같이 불러와 저장한 게임 계정들을 잇는다. 이후에는 한 게임 UID만 넣어도 다른 게임 결과를 같이 불러온다 */
    @PostMapping("/link")
    public List<JobView> link(@Valid @RequestBody LinkRequest request) {
        return jobService.link(request.ids());
    }

    /** 이 작업의 계정을 묶음에서 뺀다 */
    @DeleteMapping("/{id}/link")
    public JobView unlink(@PathVariable String id) {
        return jobService.unlink(id);
    }
}
