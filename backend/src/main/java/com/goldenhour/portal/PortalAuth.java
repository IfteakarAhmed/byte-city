package com.goldenhour.portal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Resolves the signed-in user from the session cookie and enforces status and role checks. */
@Component
class PortalAuth {
    private final Sessions sessions;

    PortalAuth(Sessions sessions) {
        this.sessions = sessions;
    }

    PortalUser requireSignedIn(HttpServletRequest request) {
        return sessions.current(request).orElseThrow(
                () -> new PortalException(HttpStatus.UNAUTHORIZED, "NOT_SIGNED_IN", "Please sign in."));
    }

    PortalUser requireApproved(HttpServletRequest request) {
        PortalUser user = requireSignedIn(request);
        if ("PENDING".equals(user.status())) {
            throw new PortalException(HttpStatus.FORBIDDEN, "PENDING",
                    "Your account is waiting for approval by the City Banking Office.");
        }
        if ("SUSPENDED".equals(user.status())) {
            throw new PortalException(HttpStatus.FORBIDDEN, "SUSPENDED",
                    "Your bank's portal access has been suspended.");
        }
        if (!user.isApproved()) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED", "Account is not approved.");
        }
        return user;
    }

    PortalUser requireAdmin(HttpServletRequest request) {
        PortalUser user = requireApproved(request);
        if (!user.isAdmin()) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED", "Admin access required.");
        }
        return user;
    }

    PortalUser requireBank(HttpServletRequest request) {
        PortalUser user = requireApproved(request);
        if (user.isAdmin() || user.bank() == null) {
            throw new PortalException(HttpStatus.FORBIDDEN, "NOT_ALLOWED", "Bank officer access required.");
        }
        return user;
    }
}
