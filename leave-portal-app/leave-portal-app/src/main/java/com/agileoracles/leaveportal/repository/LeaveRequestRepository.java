package com.agileoracles.leaveportal.repository;

import com.agileoracles.leaveportal.model.LeaveRequestRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequestRecord, Long> {

    // Used by Phase 4's list endpoint — a user only ever sees their own files.
    List<LeaveRequestRecord> findByUserEmailOrderByCreatedAtDesc(String userEmail);

    // Used by Phase 4's download endpoint to look up metadata (and verify
    // ownership) before streaming the object back from OCI.
    Optional<LeaveRequestRecord> findByOciObjectName(String ociObjectName);
}