package com.agileoracles.leaveportal.controller;

import com.agileoracles.leaveportal.dto.LeaveResponse;
import com.agileoracles.leaveportal.model.LeaveRequestRecord;
import com.agileoracles.leaveportal.repository.LeaveRequestRepository;
import com.agileoracles.leaveportal.service.LeaveCategorizationService;
import com.agileoracles.leaveportal.service.OciStorageService;
import com.oracle.bmc.objectstorage.responses.GetObjectResponse;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/api/leave")
public class LeaveController {

    // Core part only - .txt files. (.pdf support is the bonus challenge, not included here.)
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("txt");

    private final LeaveCategorizationService categorizationService;
    private final OciStorageService ociStorageService;
    private final LeaveRequestRepository leaveRequestRepository;

    public LeaveController(LeaveCategorizationService categorizationService,
                           OciStorageService ociStorageService,
                           LeaveRequestRepository leaveRequestRepository) {
        this.categorizationService = categorizationService;
        this.ociStorageService = ociStorageService;
        this.leaveRequestRepository = leaveRequestRepository;
    }

    @PostMapping("/upload")
    public ResponseEntity<LeaveResponse> upload(@RequestParam("file") MultipartFile file,
                                                Authentication authentication) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uploaded file is empty");
        }

        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed";
        String extension = getExtension(fileName);

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Unsupported file type: ." + extension + ". Only .txt is supported.");
        }

        String textContent = new String(file.getBytes(), StandardCharsets.UTF_8);

        var categorization = categorizationService.categorize(textContent);

        String username = resolveUsername(authentication);

        OciStorageService.UploadResult uploadResult = ociStorageService.upload(
                username,
                fileName,
                new ByteArrayInputStream(file.getBytes()),
                file.getSize(),
                file.getContentType()
        );

        Instant uploadedAt = Instant.now();

        LeaveRequestRecord record = new LeaveRequestRecord(
                username,
                fileName,
                categorization.category(),
                categorization.reason(),
                uploadedAt,
                uploadResult.objectName(),
                uploadResult.objectId()
        );
        leaveRequestRepository.save(record);

        LeaveResponse response = new LeaveResponse(
                username,
                fileName,
                categorization.category(),
                categorization.reason(),
                uploadedAt,
                uploadResult.objectName(),
                uploadResult.objectId()
        );

        return ResponseEntity.ok(response);
    }

    @GetMapping("/files")
    public ResponseEntity<List<String>> listFiles() {
        return ResponseEntity.ok(ociStorageService.listObjectNames());
    }

    @GetMapping("/files/{objectName}")
    public ResponseEntity<InputStreamResource> downloadFile(@PathVariable String objectName) {
        GetObjectResponse ociResponse = ociStorageService.download(objectName);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", "attachment; filename=\"" + objectName + "\"")
                .body(new InputStreamResource(ociResponse.getInputStream()));
    }

    private String getExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex == -1 || dotIndex == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
    }

    private String resolveUsername(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        if (principal instanceof OidcUser oidcUser) {
            return oidcUser.getEmail() != null ? oidcUser.getEmail() : oidcUser.getSubject();
        }
        if (principal instanceof Jwt jwt) {
            String email = jwt.getClaimAsString("email");
            return email != null ? email : jwt.getSubject();
        }
        return authentication.getName();
    }
}