package com.neora.shared.admin;

/** Explicit reporting classification. It never alters access to an owned record or its audit. */
public enum ReportDataScope {
    BUSINESS, QA, ALL;

    public String predicate(String qualifiedUserColumn) {
        if (!qualifiedUserColumn.matches("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*){1,2}")) {
            throw new IllegalArgumentException("Use a qualified, static SQL user column");
        }
        if (this == ALL) return "TRUE";
        String exists = "EXISTS(SELECT 1 FROM reporting.test_accounts qa_account WHERE qa_account.user_id=" + qualifiedUserColumn + ")";
        return this == QA ? exists : "NOT " + exists;
    }
}
