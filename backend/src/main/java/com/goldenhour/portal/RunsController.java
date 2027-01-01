package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/runs")
class RunsController {
    private final PortalAuth auth;
    private final RunLookup runs;
    private final CaseQueries cases;

    RunsController(PortalAuth auth, RunLookup runs, CaseQueries cases) {
        this.auth = auth;
        this.runs = runs;
        this.cases = cases;
    }

    record RunDto(String runKey, String runId, String status, OffsetDateTime startedAt, OffsetDateTime endsAt,
                  OffsetDateTime cityNow, int secondsPerMinute, int caseCount) {
    }

    @GetMapping
    List<RunDto> list(HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        return runs.allNewestFirst().stream().map(r -> new RunDto(
                r.runKey(),
                r.runId(),
                r.status(),
                r.startedAt(),
                r.endsAt(),
                r.cityNow(),
                r.secondsPerMinute() == null ? 0 : r.secondsPerMinute(),
                cases.countVisible(r.runKey(), user)
        )).toList();
    }
}
