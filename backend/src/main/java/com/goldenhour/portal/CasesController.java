package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cases")
class CasesController {
    private final PortalAuth auth;
    private final RunLookup runs;
    private final CaseQueries queries;

    CasesController(PortalAuth auth, RunLookup runs, CaseQueries queries) {
        this.auth = auth;
        this.runs = runs;
        this.queries = queries;
    }

    record CorrectionInput(Long stepId, String note) {
    }

    @GetMapping
    CaseQueries.CasesResponse list(@RequestParam(value = "run", required = false) String runKey,
                                   @RequestParam(value = "view", required = false) String view,
                                   HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        RunLookup.Row run = runs.resolve(runKey).orElse(null);
        return queries.list(run, view, user);
    }

    @GetMapping("/{id}")
    CaseQueries.CaseDetail detail(@PathVariable("id") String id,
                                  @RequestParam(value = "run", required = false) String runKey,
                                  HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        RunLookup.Row run = runs.resolve(runKey).orElse(null);
        return queries.detail(run, id, user);
    }

    @PostMapping("/{id}/correction")
    CaseQueries.CorrectionDto correct(@PathVariable("id") String id,
                                      @RequestParam(value = "run", required = false) String runKey,
                                      @RequestBody CorrectionInput input,
                                      HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        if (input == null || input.stepId() == null) {
            throw new PortalException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Provide a stepId and note.");
        }
        RunLookup.Row run = runs.resolve(runKey).orElse(null);
        return queries.addCorrection(run, id, input.stepId(), input.note(), user);
    }
}
