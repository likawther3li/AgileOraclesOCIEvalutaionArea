package com.agileoracles.leaveportal.service;

import com.agileoracles.leaveportal.model.LeaveCategory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LeaveCategorizationService {

    // Order matters: first matching category wins.
    private static final Map<LeaveCategory, List<String>> KEYWORD_MAP = new LinkedHashMap<>();

    static {
        KEYWORD_MAP.put(LeaveCategory.SICK_LEAVE, List.of("doctor", "hospital", "fever", "surgery"));
        KEYWORD_MAP.put(LeaveCategory.ANNUAL_LEAVE, List.of("vacation", "holiday", "family"));
        KEYWORD_MAP.put(LeaveCategory.EMERGENCY_LEAVE, List.of("emergency", "urgent"));
        KEYWORD_MAP.put(LeaveCategory.MATERNITY_LEAVE, List.of("maternity", "childbirth"));
        KEYWORD_MAP.put(LeaveCategory.UNPAID_LEAVE, List.of("unpaid"));
    }

    public record CategorizationResult(LeaveCategory category, String reason) {
    }

    public CategorizationResult categorize(String content) {
        String lowerCased = content == null ? "" : content.toLowerCase();

        for (Map.Entry<LeaveCategory, List<String>> entry : KEYWORD_MAP.entrySet()) {
            List<String> matched = entry.getValue().stream()
                    .filter(lowerCased::contains)
                    .toList();

            if (!matched.isEmpty()) {
                String reason = "Matched keyword(s): " + String.join(", ", matched);
                return new CategorizationResult(entry.getKey(), reason);
            }
        }

        return new CategorizationResult(LeaveCategory.OTHER, "No matching keywords found");
    }
}
