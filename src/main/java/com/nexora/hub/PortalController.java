package com.nexora.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class PortalController {
    private final JdbcTemplate jdbc;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(12);
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String openAiKey;
    private final String openAiModel;

    PortalController(JdbcTemplate jdbc, JwtService jwtService, ObjectMapper objectMapper,
                     @Value("${app.openai-api-key:}") String openAiKey,
                     @Value("${app.openai-model:gpt-4o-mini}") String openAiModel) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
        this.openAiKey = openAiKey;
        this.openAiModel = openAiModel;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @PostMapping("/auth/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        List<Map<String, Object>> users = jdbc.queryForList(
                "SELECT id, email, full_name, password_hash, role FROM users WHERE email = ? LIMIT 1",
                request.email().trim().toLowerCase());
        if (users.isEmpty() || !passwordEncoder.matches(request.password(), (String) users.getFirst().get("password_hash"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
        }
        Map<String, Object> row = users.getFirst();
        long id = ((Number) row.get("id")).longValue();
        String role = (String) row.get("role");
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", id);
        user.put("email", row.get("email"));
        user.put("fullName", row.get("full_name"));
        user.put("role", role);
        return ResponseEntity.ok(Map.of("token", jwtService.createToken(id, role), "user", user));
    }

    @GetMapping("/auth/me")
    UserView me(Authentication authentication) {
        long id = userId(authentication);
        return jdbc.queryForObject(
                "SELECT id, email, full_name, role, created_at FROM users WHERE id = ?",
                (rs, rowNum) -> new UserView(rs.getLong("id"), rs.getString("email"), rs.getString("full_name"),
                        rs.getString("role"), rs.getTimestamp("created_at").toInstant().toString()), id);
    }

    @PatchMapping("/auth/password")
    Map<String, String> changePassword(Authentication authentication, @Valid @RequestBody PasswordRequest request) {
        long id = userId(authentication);
        String currentHash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, id);
        if (!passwordEncoder.matches(request.currentPassword(), currentHash)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your current password does not match.");
        }
        jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?", passwordEncoder.encode(request.newPassword()), id);
        return Map.of("message", "Password updated.");
    }

    @GetMapping("/announcements")
    List<AnnouncementView> announcements() {
        return jdbc.query("""
                SELECT a.id, a.title, a.body, a.created_at, u.full_name AS author
                FROM announcements a JOIN users u ON u.id = a.created_by
                ORDER BY a.created_at DESC LIMIT 50
                """, (rs, rowNum) -> new AnnouncementView(rs.getLong("id"), rs.getString("title"), rs.getString("body"),
                rs.getTimestamp("created_at").toInstant().toString(), rs.getString("author")));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/students")
    ResponseEntity<?> createStudent(@Valid @RequestBody StudentRequest request) {
        try {
                long id = insertAndGetId("INSERT INTO users (email, full_name, password_hash, role) VALUES (?, ?, ?, 'student')",
                    request.email().trim().toLowerCase(), request.fullName().trim(),
                    passwordEncoder.encode(request.temporaryPassword()));
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id, "email", request.email().trim().toLowerCase(),
                    "fullName", request.fullName().trim(), "role", "student"));
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account already exists for that email.");
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/students")
    List<StudentView> students() {
        return jdbc.query("""
                SELECT id, email, full_name, created_at FROM users
                WHERE role = 'student' ORDER BY created_at DESC LIMIT 200
                """, (rs, rowNum) -> new StudentView(rs.getLong("id"), rs.getString("email"),
                rs.getString("full_name"), rs.getTimestamp("created_at").toInstant().toString()));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/announcements")
    ResponseEntity<?> createAnnouncement(Authentication authentication, @Valid @RequestBody AnnouncementRequest request) {
        long id = insertAndGetId("INSERT INTO announcements (title, body, created_by) VALUES (?, ?, ?)",
            request.title().trim(), request.body().trim(), userId(authentication));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id, "title", request.title().trim(), "body", request.body().trim()));
    }

    @PostMapping("/contact")
    ResponseEntity<?> contact(@Valid @RequestBody ContactRequest request) {
        jdbc.update("INSERT INTO contact_messages (name, email, message) VALUES (?, ?, ?)",
                request.name().trim(), request.email().trim().toLowerCase(), request.message().trim());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("message", "Thanks. Your message has been received."));
    }

    @PostMapping("/newsletter")
    ResponseEntity<?> newsletter(@Valid @RequestBody NewsletterRequest request) {
        jdbc.update("INSERT IGNORE INTO newsletter_subscribers (email) VALUES (?)", request.email().trim().toLowerCase());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("message", "You are on the list."));
    }

    @PostMapping("/ai/chat")
    Map<String, String> chat(Authentication authentication, @Valid @RequestBody ChatRequest request) throws Exception {
        userId(authentication);
        if (openAiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The AI assistant is not configured yet. Add OPENAI_API_KEY to the server environment.");
        }
        Map<String, Object> payload = Map.of(
                "model", openAiModel,
                "max_completion_tokens", 500,
                "messages", List.of(
                        Map.of("role", "system", "content", "You are the NEXORA HUB student assistant. Give concise, helpful answers about learning, technology, and navigating the student portal. Do not claim access to private student records or invent official announcements. Direct students to the portal administrator for account-specific support."),
                        Map.of("role", "user", "content", request.message().trim())));
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/chat/completions"))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + openAiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> result = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() < 200 || result.statusCode() >= 300) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The AI assistant is temporarily unavailable.");
        }
        JsonNode content = objectMapper.readTree(result.body()).path("choices").path(0).path("message").path("content");
        return Map.of("reply", content.isTextual() ? content.asText() : "I couldn't form a response just now. Please try again.");
    }

    private long userId(Authentication authentication) {
        return Long.parseLong(authentication.getName());
    }

    private long insertAndGetId(String sql, Object... values) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update((Connection connection) -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) throw new IllegalStateException("The database did not return a new record ID.");
        return key.longValue();
    }

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) { }
    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 12, max = 200) String newPassword) { }
    public record StudentRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(min = 2, max = 120) String fullName,
                                 @NotBlank @Size(min = 12, max = 200) String temporaryPassword) { }
    public record AnnouncementRequest(@NotBlank @Size(min = 3, max = 160) String title, @NotBlank @Size(min = 5, max = 5000) String body) { }
    public record ContactRequest(@NotBlank @Size(min = 2, max = 120) String name, @NotBlank @Email @Size(max = 254) String email,
                                 @NotBlank @Size(min = 10, max = 4000) String message) { }
    public record NewsletterRequest(@NotBlank @Email @Size(max = 254) String email) { }
    public record ChatRequest(@NotBlank @Size(max = 2000) String message) { }
    public record UserView(long id, String email, String fullName, String role, String createdAt) { }
    public record StudentView(long id, String email, String fullName, String createdAt) { }
    public record AnnouncementView(long id, String title, String body, String createdAt, String author) { }
}

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> validation(MethodArgumentNotValidException exception) {
        FieldError fieldError = exception.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = fieldError == null ? "Check the submitted information and try again." : fieldError.getDefaultMessage();
        return ResponseEntity.badRequest().body(Map.of("error", message == null ? "Invalid request." : message));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> status(ResponseStatusException exception) {
        String message = exception.getReason() == null ? "Request failed." : exception.getReason();
        return ResponseEntity.status(exception.getStatusCode()).body(Map.of("error", message));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> unexpected(Exception exception) {
        return ResponseEntity.internalServerError().body(Map.of("error", "Something went wrong. Please try again shortly."));
    }
}
