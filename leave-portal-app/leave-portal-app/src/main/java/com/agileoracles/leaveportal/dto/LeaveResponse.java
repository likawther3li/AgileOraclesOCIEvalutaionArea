package com.agileoracles.leaveportal.dto;

import com.agileoracles.leaveportal.model.LeaveCategory;
import java.time.Instant;

public record LeaveResponse(
        String authenticatedUser,
        String fileName,
        LeaveCategory category,
        String matchedReason,
        Instant uploadedAt,
        String ociObjectName,
        String ociObjectId
) {
}
