package com.agileoracles.categorizer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.*;
import java.util.List;

/**
 * Standalone program (Phase 5). Reads leave_requests rows where
 * leave_category is NULL, asks Groq (Llama) to classify reason_for_leave,
 * and updates each row with the resulting category.
 *
 * Run with environment variables set:
 *   DB_URL, DB_USERNAME, DB_PASSWORD, GROQ_API_KEY
 */
public class LeaveCategorizer {

    private static final List<String> VALID_CATEGORIES = List.of(
            "SICK_LEAVE", "ANNUAL_LEAVE", "EMERGENCY_LEAVE",
            "MATERNITY_LEAVE", "UNPAID_LEAVE", "OTHER"
    );

    private static final String GROQ_URL = "https://api.groq.com/openai/v1/chat/completions";

    public static void main(String[] args) throws Exception {
        String dbUrl = requireEnv("DB_URL");
        String dbUser = requireEnv("DB_USERNAME");
        String dbPassword = requireEnv("DB_PASSWORD");
        String apiKey = requireEnv("GROQ_API_KEY");

        try (Connection conn = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            System.out.println("Connected to database.");

            List<PendingRecord> pending = fetchPendingRecords(conn);
            System.out.println("Found " + pending.size() + " record(s) with no category.");

            for (PendingRecord record : pending) {
                try {
                    String category = classifyWithGroq(record.reasonForLeave(), apiKey);
                    updateCategory(conn, record.id(), category);
                    System.out.println("Updated id=" + record.id() + " -> " + category);
                } catch (Exception e) {
                    System.err.println("Failed to categorize id=" + record.id() + ": " + e.getMessage());
                }
            }
        }

        System.out.println("Done.");
    }

    private record PendingRecord(long id, String reasonForLeave) {
    }

    private static List<PendingRecord> fetchPendingRecords(Connection conn) throws SQLException {
        String sql = "SELECT id, reason_for_leave FROM leave_requests WHERE leave_category IS NULL";
        List<PendingRecord> results = new java.util.ArrayList<>();

        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                results.add(new PendingRecord(rs.getLong("id"), rs.getString("reason_for_leave")));
            }
        }
        return results;
    }

    private static void updateCategory(Connection conn, long id, String category) throws SQLException {
        String sql = "UPDATE leave_requests SET leave_category = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, category);
            ps.setLong(2, id);
            ps.executeUpdate();
        }
    }

    private static String classifyWithGroq(String reasonText, String apiKey) throws IOException, InterruptedException {
        String prompt = """
                Classify the following leave request reason into exactly ONE of these categories:
                SICK_LEAVE, ANNUAL_LEAVE, EMERGENCY_LEAVE, MATERNITY_LEAVE, UNPAID_LEAVE, OTHER

                Respond with ONLY the category name, nothing else.

                Reason: %s
                """.formatted(reasonText);

        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", prompt);

        JsonArray messages = new JsonArray();
        messages.add(message);

        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", "llama-3.3-70b-versatile");
        requestBody.add("messages", messages);

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(GROQ_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new IOException("Groq API error " + response.statusCode() + ": " + response.body());
        }

        JsonObject responseJson = JsonParser.parseString(response.body()).getAsJsonObject();
        String rawText = responseJson
                .getAsJsonArray("choices").get(0).getAsJsonObject()
                .getAsJsonObject("message")
                .get("content").getAsString()
                .trim();

        return VALID_CATEGORIES.contains(rawText) ? rawText : "OTHER";
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required environment variable: " + name);
        }
        return value;
    }
}