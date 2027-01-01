package com.goldenhour.portal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Forwards BrowserRouter page routes from frontend/src/App.tsx to index.html. */
@Controller
class SpaController {

    @GetMapping({
            "/signin",
            "/signup",
            "/waiting",
            "/suspended",
            "/cases",
            "/cases/{id}",
            "/freezes",
            "/notices",
            "/documents",
            "/documents/{id}",
            "/admin/banks",
            "/admin/activity",
            "/admin/failures",
            "/admin/cost"
    })
    String index() {
        return "forward:/index.html";
    }
}
