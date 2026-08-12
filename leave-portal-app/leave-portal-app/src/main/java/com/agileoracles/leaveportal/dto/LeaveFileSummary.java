package com.agileoracles.leaveportal.dto;

import com.agileoracles.leaveportal.model.LeaveCategory;
import java.time.Instant;

// What the "list my files" UI actually needs — enough to render a table
// without a second round-trip to Object Storage per row.
public record LeaveFileSummary(
        String ociObjectName,
        String attachedFilename,
        LeaveCategory leaveCategory,   // may be null if the LLM job hasn't run yet
        String userEmail,
        Instant createdAt
) {
}