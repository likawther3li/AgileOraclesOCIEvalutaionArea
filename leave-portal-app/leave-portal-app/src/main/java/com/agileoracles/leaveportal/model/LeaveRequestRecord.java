package com.agileoracles.leaveportal.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "leave_requests")
public class LeaveRequestRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String authenticatedUser;

    private String fileName;

    @Enumerated(EnumType.STRING)
    private LeaveCategory category;

    @Column(length = 1000)
    private String matchedReason;

    private Instant uploadedAt;

    private String ociObjectName;

    private String ociObjectId;

    protected LeaveRequestRecord() {
        // JPA
    }

    public LeaveRequestRecord(String authenticatedUser, String fileName, LeaveCategory category,
                               String matchedReason, Instant uploadedAt,
                               String ociObjectName, String ociObjectId) {
        this.authenticatedUser = authenticatedUser;
        this.fileName = fileName;
        this.category = category;
        this.matchedReason = matchedReason;
        this.uploadedAt = uploadedAt;
        this.ociObjectName = ociObjectName;
        this.ociObjectId = ociObjectId;
    }

    public Long getId() {
        return id;
    }

    public String getAuthenticatedUser() {
        return authenticatedUser;
    }

    public String getFileName() {
        return fileName;
    }

    public LeaveCategory getCategory() {
        return category;
    }

    public String getMatchedReason() {
        return matchedReason;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public String getOciObjectName() {
        return ociObjectName;
    }

    public String getOciObjectId() {
        return ociObjectId;
    }
}
