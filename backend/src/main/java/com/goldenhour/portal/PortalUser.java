package com.goldenhour.portal;

record PortalUser(long id, String role, String bank, String name, String email, String status) {
    boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    boolean isApproved() {
        return "APPROVED".equals(status);
    }

    Me toMe() {
        return new Me(role, name, bank, Banks.name(bank), status);
    }
}
