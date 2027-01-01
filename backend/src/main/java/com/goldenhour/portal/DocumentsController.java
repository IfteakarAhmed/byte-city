package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/documents")
class DocumentsController {
    private final PortalAuth auth;
    private final RunLookup runs;
    private final DocumentLibrary library;

    DocumentsController(PortalAuth auth, RunLookup runs, DocumentLibrary library) {
        this.auth = auth;
        this.runs = runs;
        this.library = library;
    }

    record DocumentItem(String id, String title, String kind, String issued, String effective,
                        String state, boolean usedForFreezes) {
    }

    record DocumentDetail(String id, String title, String kind, String issued, String effective,
                          String state, boolean usedForFreezes, String text) {
    }

    @GetMapping
    List<DocumentItem> list(@RequestParam(value = "run", required = false) String runKey,
                            HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        RunLookup.Row run = runs.resolve(runKey).orElse(null);
        return library.all(run).stream()
                .filter(d -> library.visibleTo(d, user))
                .map(d -> new DocumentItem(d.id(), d.title(), d.kind(), d.issued(), d.effective(),
                        d.state(), d.usedForFreezes()))
                .toList();
    }

    @GetMapping("/{id}")
    DocumentDetail detail(@PathVariable("id") String id,
                          @RequestParam(value = "run", required = false) String runKey,
                          HttpServletRequest request) {
        PortalUser user = auth.requireApproved(request);
        RunLookup.Row run = runs.resolve(runKey).orElse(null);
        DocumentLibrary.View doc = library.find(id, run)
                .orElseThrow(() -> new PortalException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Document not found."));
        if (!library.visibleTo(doc, user)) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED",
                    "This document belongs to another bank.");
        }
        return new DocumentDetail(doc.id(), doc.title(), doc.kind(), doc.issued(), doc.effective(),
                doc.state(), doc.usedForFreezes(), doc.text());
    }
}
