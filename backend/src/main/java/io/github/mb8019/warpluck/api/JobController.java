package io.github.mb8019.warpluck.api;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.job.JobService;
import io.github.mb8019.warpluck.job.JobView;

/** 작업 id는 요청한 사람만 아는 무작위 값이라, 이 id가 있어야 결과 조회·저장·삭제를 할 수 있다 */
@RestController
@RequestMapping("/api/jobs/{id}")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping
    public JobView get(@PathVariable String id) {
        return jobService.get(id);
    }

    /** 받아온 기록을 UID로 저장한다. 이후에는 UID만 입력해도 결과를 볼 수 있고, 불러올 때마다 새 기록이 쌓인다 */
    @PostMapping("/save")
    public JobView save(@PathVariable String id) {
        return jobService.save(id);
    }

    @DeleteMapping("/saved")
    public JobView deleteSaved(@PathVariable String id) {
        return jobService.deleteSaved(id);
    }
}
