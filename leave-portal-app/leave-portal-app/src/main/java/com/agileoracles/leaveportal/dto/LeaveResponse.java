package com.agileoracles.leaveportal.dto;

import com.agileoracles.leaveportal.model.LeaveCategory;
import java.time.Instant;

public record LeaveResponse(
        String userEmail,
        String attachedFilename,
        LeaveCategory leaveCategory,   // nullable now — filled later by the Phase 5 background job
        String reasonForLeave,
        Instant createdAt,
        String ociObjectName,
        String ociObjectId,
        String ociBucketName
) {
}