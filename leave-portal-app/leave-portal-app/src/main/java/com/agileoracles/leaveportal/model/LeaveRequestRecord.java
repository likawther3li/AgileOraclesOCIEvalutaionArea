package com.agileoracles.leaveportal.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "leave_requests")
public class LeaveRequestRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_email")
    private String userEmail;

    @Column(name = "attached_filename")
    private String attachedFilename;

    @Column(name = "reason_for_leave", length = 1000)
    private String reasonForLeave;

    // Starts NULL. A separate background job (Phase 5) fills this using an LLM.
    @Enumerated(EnumType.STRING)
    @Column(name = "leave_category")
    private LeaveCategory leaveCategory;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "oci_object_name")
    private String ociObjectName;

    @Column(name = "oci_object_id")
    private String ociObjectId;

    @Column(name = "oci_bucket_name")
    private String ociBucketName;

    protected LeaveRequestRecord() {
        // JPA
    }

    // No category param — leaveCategory stays null until the background job updates it.
    public LeaveRequestRecord(String userEmail, String attachedFilename, String reasonForLeave,
                              Instant createdAt, String ociObjectName, String ociObjectId,
                              String ociBucketName) {
        this.userEmail = userEmail;
        this.attachedFilename = attachedFilename;
        this.reasonForLeave = reasonForLeave;
        this.createdAt = createdAt;
        this.ociObjectName = ociObjectName;
        this.ociObjectId = ociObjectId;
        this.ociBucketName = ociBucketName;
    }

    public Long getId() {
        return id;
    }

    public String getUserEmail() {
        return userEmail;
    }

    public String getAttachedFilename() {
        return attachedFilename;
    }

    public String getReasonForLeave() {
        return reasonForLeave;
    }

    public LeaveCategory getLeaveCategory() {
        return leaveCategory;
    }

    // Needed so the Phase 5 background job can update the category later.
    public void setLeaveCategory(LeaveCategory leaveCategory) {
        this.leaveCategory = leaveCategory;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getOciObjectName() {
        return ociObjectName;
    }

    public String getOciObjectId() {
        return ociObjectId;
    }

    public String getOciBucketName() {
        return ociBucketName;
    }
}