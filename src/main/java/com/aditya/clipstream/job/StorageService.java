package com.aditya.clipstream.job;

import com.aditya.clipstream.common.ApiException;
import com.aditya.clipstream.config.ClipStreamProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Local disk layout: {@code <storage>/<jobId>/source.mp4, audio.wav, transcript.json, clip-01.mp4 ...}.
 * Each stage writes its artifact under a temporary name and atomically renames it when done,
 * so a crash never leaves a half-written file that a resumed job would mistake for finished work.
 */
@Component
public class StorageService {

    public record StoredUpload(Path path, String sha256, long size) {}

    private final Path root;

    public StorageService(ClipStreamProperties props) throws IOException {
        this.root = props.storageDir().toAbsolutePath().normalize();
        Files.createDirectories(root.resolve("incoming"));
    }

    /** Streams the upload to disk while hashing it in the same pass (no second read for the SHA-256). */
    public StoredUpload saveIncoming(MultipartFile file, String extension) throws IOException {
        Path target = root.resolve("incoming").resolve(UUID.randomUUID() + extension);
        MessageDigest sha256 = sha256();
        try (InputStream in = new DigestInputStream(file.getInputStream(), sha256)) {
            long size = Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            return new StoredUpload(target, HexFormat.of().formatHex(sha256.digest()), size);
        }
    }

    public void moveIntoJob(Path upload, Long jobId, String fileName) throws IOException {
        Files.move(upload, jobDir(jobId).resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
    }

    public Path jobDir(Long jobId) {
        Path dir = root.resolve(String.valueOf(jobId));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return dir;
    }

    /** Resolves a file inside a job directory, refusing anything that escapes it (path traversal). */
    public Path fileInJob(Long jobId, String fileName) {
        Path dir = jobDir(jobId);
        Path file = dir.resolve(fileName).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            throw new ApiException.NotFound("File not found");
        }
        return file;
    }

    public void deleteJobDir(Long jobId) {
        Path dir = root.resolve(String.valueOf(jobId));
        if (!Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(StorageService::deleteQuietly);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
