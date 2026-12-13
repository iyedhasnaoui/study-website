package com.studywebsite.service;

import com.studywebsite.model.ResourceType;
import com.studywebsite.service.media.FileRollback;
import com.studywebsite.service.media.PdfArtifacts;
import com.studywebsite.service.media.InvalidMediaFileException;
import com.studywebsite.service.media.MediaFileInspector;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LearningMaterialStorageService {
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "application/pdf",
            "audio/mpeg", "audio/mp4", "audio/wav", "audio/webm", "audio/ogg",
            "video/mp4", "video/webm", "video/quicktime", "video/ogg"
    );

    @Value("${app.upload.material-directory:uploads/materials}")
    private String uploadDirectory;

    public StoredMaterial store(MultipartFile file, ResourceType requestedType) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Choose a material file to upload");
        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Only PDF, audio, and video learning materials are supported");
        }
        ResourceType detected = detectType(contentType);
        if (requestedType != detected) {
            throw new IllegalArgumentException("The selected material type does not match the uploaded file");
        }

        if (file.getSize() > 50L * 1024L * 1024L) {
            throw new IllegalArgumentException("Each material must be 50 MB or smaller");
        }
        if (detected == ResourceType.PDF) {
            try (InputStream input = file.getInputStream()) {
                if (!java.util.Arrays.equals(input.readNBytes(5), new byte[]{'%', 'P', 'D', 'F', '-'})) {
                    throw new IllegalArgumentException("The selected PDF does not contain valid PDF data");
                }
            } catch (IOException exception) {
                throw new IllegalStateException("The material could not be inspected", exception);
            }
        }

        // Store the MIME type of the verified content rather than the client's claim.
        try {
            contentType = MediaFileInspector.inspect(file, MediaFileInspector.Category.valueOf(detected.name()));
        } catch (InvalidMediaFileException exception) {
            throw new IllegalArgumentException(exception.getMessage());
        }

        try {
            Path root = Path.of(uploadDirectory).toAbsolutePath().normalize();
            Files.createDirectories(root);
            String originalName = file.getOriginalFilename() == null ? "material" : Path.of(file.getOriginalFilename().replace('\\', '/')).getFileName().toString();
            if (detected == ResourceType.PDF) {
                Path target = root.resolve(PdfArtifacts.filename(UUID.randomUUID()));
                long size = PdfArtifacts.render(file, target);
                return new StoredMaterial(target.toString(), originalName, contentType, size);
            }
            String extension = extension(originalName);
            Path target = root.resolve(UUID.randomUUID() + extension).normalize();
            if (!target.startsWith(root)) throw new IllegalArgumentException("Invalid material filename");
            FileRollback.requireHeadroom(root, file.getSize());
            try (InputStream input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException exception) {
                FileRollback.delete(target);
                throw exception;
            }
            FileRollback.deleteUnlessCommitted(target);
            return new StoredMaterial(target.toString(), originalName, contentType, file.getSize());
        } catch (IOException exception) {
            throw new IllegalStateException("The material could not be stored", exception);
        }
    }

    public FileSystemResource load(String storedPath) {
        Path root = Path.of(uploadDirectory).toAbsolutePath().normalize();
        Path path = Path.of(storedPath).toAbsolutePath().normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(PdfArtifacts.document(path))) {
            throw new IllegalArgumentException("Material file not found");
        }
        return new FileSystemResource(PdfArtifacts.document(path));
    }

    /** Deletes the stored material file from disk. Returns true if the file was removed. */
    public boolean delete(String storedPath) {
        try {
            Path root = Path.of(uploadDirectory).toAbsolutePath().normalize();
            Path path = Path.of(storedPath).toAbsolutePath().normalize();
            if (!path.startsWith(root)) {
                throw new IllegalArgumentException("Invalid material path");
            }
            if (PdfArtifacts.isRendered(path.getFileName().toString()) && Files.isDirectory(path)) {
                PdfArtifacts.delete(path);
                return Files.notExists(path);
            }
            return Files.deleteIfExists(path);
        } catch (IOException exception) {
            throw new IllegalStateException("The material file could not be deleted", exception);
        }
    }

    private ResourceType detectType(String contentType) {
        if (contentType.equals("application/pdf")) return ResourceType.PDF;
        if (contentType.startsWith("audio/")) return ResourceType.AUDIO;
        return ResourceType.VIDEO;
    }

    private String extension(String filename) {
        int index = filename.lastIndexOf('.');
        if (index < 0) return "";
        String extension = filename.substring(index).toLowerCase(Locale.ROOT);
        return extension.matches("\\.[a-z0-9]{1,8}") ? extension : "";
    }

    public record StoredMaterial(String path, String originalFilename, String contentType, long sizeBytes) {
    }
}
