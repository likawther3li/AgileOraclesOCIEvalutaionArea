package com.agileoracles.leaveportal.repository;

import com.agileoracles.leaveportal.model.LeaveRequestRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequestRecord, Long> {
}
