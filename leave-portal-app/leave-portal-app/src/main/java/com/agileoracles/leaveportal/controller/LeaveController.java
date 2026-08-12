package com.agileoracles.leaveportal.controller;

import com.agileoracles.leaveportal.dto.LeaveFileSummary;
import com.agileoracles.leaveportal.dto.LeaveResponse;
import com.agileoracles.leaveportal.model.LeaveRequestRecord;
import com.agileoracles.leaveportal.repository.LeaveRequestRepository;
import com.agileoracles.leaveportal.service.OciStorageService;
import com.oracle.bmc.objectstorage.responses.GetObjectResponse;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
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

    // Bonus: PDF support added alongside the original .txt support.
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("txt", "pdf");

    private final OciStorageService ociStorageService;
    private final LeaveRequestRepository leaveRequestRepository;

    public LeaveController(OciStorageService ociStorageService,
                           LeaveRequestRepository leaveRequestRepository) {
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
                    "Unsupported file type: ." + extension + ". Only .txt and .pdf are supported.");
        }

        // The raw reason text goes straight to the DB. Categorization no longer
        // happens here — Phase 5's background job reads this column later and
        // fills leave_category via an LLM call.
        String textContent = extractText(file, extension);

        String username = resolveUsername(authentication);

        OciStorageService.UploadResult uploadResult = ociStorageService.upload(
                username,
                fileName,
                new ByteArrayInputStream(file.getBytes()),
                file.getSize(),
                file.getContentType()
        );

        Instant createdAt = Instant.now();

        LeaveRequestRecord record = new LeaveRequestRecord(
                username,
                fileName,
                textContent,
                createdAt,
                uploadResult.objectName(),
                uploadResult.objectId(),
                ociStorageService.getBucketName()
        );
        leaveRequestRepository.save(record);

        LeaveResponse response = new LeaveResponse(
                username,
                fileName,
                null, // leaveCategory — not known yet
                textContent,
                createdAt,
                uploadResult.objectName(),
                uploadResult.objectId(),
                ociStorageService.getBucketName()
        );

        return ResponseEntity.ok(response);
    }

    // Phase 4: list — backed by the DB, not a raw OCI listing, and scoped to
    // the logged-in user only (so Kawther never sees Razan's rows, and vice versa).
    @GetMapping("/files")
    public ResponseEntity<List<LeaveFileSummary>> listFiles(Authentication authentication) {
        String username = resolveUsername(authentication);

        List<LeaveFileSummary> files = leaveRequestRepository
                .findByUserEmailOrderByCreatedAtDesc(username)
                .stream()
                .map(r -> new LeaveFileSummary(
                        r.getOciObjectName(),
                        r.getAttachedFilename(),
                        r.getLeaveCategory(),
                        r.getUserEmail(),
                        r.getCreatedAt()
                ))
                .toList();

        return ResponseEntity.ok(files);
    }

    // Phase 4: download — looks the object up in the DB first (so we know the
    // real original filename, and can confirm the caller owns it) before
    // streaming the bytes back from OCI.
    @GetMapping("/files/{objectName}")
    public ResponseEntity<InputStreamResource> downloadFile(@PathVariable String objectName,
                                                            Authentication authentication) {
        String username = resolveUsername(authentication);

        LeaveRequestRecord record = leaveRequestRepository.findByOciObjectName(objectName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

        if (!record.getUserEmail().equals(username)) {
            // Same bucket is shared with your peer — this stops you from
            // downloading each other's files through a guessed object name.
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file does not belong to you");
        }

        GetObjectResponse ociResponse = ociStorageService.download(objectName);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition",
                        "attachment; filename=\"" + record.getAttachedFilename() + "\"")
                .body(new InputStreamResource(ociResponse.getInputStream()));
    }

    private String getExtension(String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex == -1 || dotIndex == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
    }

    // Bonus: PDF support — extracts plain text from the PDF instead of reading
    // raw bytes as UTF-8 (which would produce garbage for a binary PDF file).
    private String extractText(MultipartFile file, String extension) throws IOException {
        if ("pdf".equals(extension)) {
            try (PDDocument document = Loader.loadPDF(file.getBytes())) {
                return new PDFTextStripper().getText(document);
            }
        }
        return new String(file.getBytes(), StandardCharsets.UTF_8);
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