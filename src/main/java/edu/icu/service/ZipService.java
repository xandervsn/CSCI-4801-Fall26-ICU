package edu.icu.service;

import edu.icu.data.DatabaseManager;
import edu.icu.model.Student;
import edu.icu.model.Submission;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class ZipService {
    private final DatabaseManager db;
    private final Path extractedStorageDir;

    public ZipService(DatabaseManager db, String storageDir) {
        this.db = db;
        this.extractedStorageDir = Paths.get(storageDir);
    }

    /**
     * Imports a roster.zip containing roster.csv and photos/<studentId>.jpg (or .png).
     * CSV Format: student_id,first_name,last_name,email,section
     */
    public int importRosterZip(String zipFilePath) throws IOException {
        Path zipPath = Paths.get(zipFilePath.trim());
        if (!Files.exists(zipPath)) {
            throw new FileNotFoundException("Roster ZIP file not found: " + zipFilePath);
        }

        Files.createDirectories(extractedStorageDir);
        Path csvFile = null;

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipPath.toFile()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path outPath = extractedStorageDir.resolve(entry.getName()).normalize();
                if (!outPath.startsWith(extractedStorageDir)) {
                    throw new IOException("Unsafe ZIP entry detected: " + entry.getName());
                }

                if (entry.isDirectory()) {
                    Files.createDirectories(outPath);
                } else {
                    Files.createDirectories(outPath.getParent());
                    Files.copy(zis, outPath, StandardCopyOption.REPLACE_EXISTING);
                    if (entry.getName().endsWith("roster.csv")) {
                        csvFile = outPath;
                    }
                }
                zis.closeEntry();
            }
        }

        if (csvFile == null || !Files.exists(csvFile)) {
            throw new IOException("Invalid roster ZIP: 'roster.csv' not found inside archive.");
        }

        int importedCount = 0;
        List<String> lines = Files.readAllLines(csvFile, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || i == 0) {
                continue;
            }

            String[] parts = line.split(",");
            if (parts.length < 5) {
                continue;
            }

            String studentId = parts[0].trim();
            String firstName = parts[1].trim();
            String lastName = parts[2].trim();
            String email = parts[3].trim();
            String section = parts[4].trim();

            String refPhotoPath = locateReferencePhoto(studentId);
            Student student = new Student(studentId, firstName, lastName, email, section, refPhotoPath);
            db.upsertStudent(student);
            importedCount++;
        }

        return importedCount;
    }

    private String locateReferencePhoto(String studentId) {
        String[] extensions = {".jpg", ".jpeg", ".png", ".txt"};
        for (String ext : extensions) {
            Path candidate = extractedStorageDir.resolve("photos").resolve(studentId + ext);
            if (Files.exists(candidate)) {
                return candidate.toAbsolutePath().toString();
            }
        }
        return "";
    }

    private void addEvidenceImage(ZipOutputStream zos, Submission submission) throws IOException {
        String liveImagePath = submission.getLiveImagePath();
        if (liveImagePath == null || liveImagePath.isBlank()) {
            return;
        }
        Path image = Paths.get(liveImagePath);
        if (!Files.isRegularFile(image)) {
            return;
        }
        String fileName = image.getFileName().toString();
        ZipEntry evidence = new ZipEntry("evidence/log_" + submission.getId() + "_" + fileName);
        zos.putNextEntry(evidence);
        Files.copy(image, zos);
        zos.closeEntry();
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * Exports all FLAGGED and ACCEPTED_WITH_OVERRIDE submissions + evidence files into an OCS ZIP package.
     */
    public String exportOcsPackage(String outputDir) throws IOException {
        List<Submission> flaggedList = db.getFlaggedOrOverriddenSubmissions();
        Path outFolder = Paths.get(outputDir.trim());
        Files.createDirectories(outFolder);

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Path exportZipPath = outFolder.resolve("OCS_Evidence_Export_" + timestamp + ".zip");

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(exportZipPath.toFile()))) {
            StringBuilder reportCsv = new StringBuilder();
            reportCsv.append("log_id,student_id,status,match_score,override_reason,operator,timestamp\n");

            for (Submission sub : flaggedList) {
                reportCsv.append(sub.getId()).append(',')
                        .append(csv(sub.getStudentId())).append(',')
                        .append(csv(sub.getStatus())).append(',')
                        .append(String.format("%.2f", sub.getMatchScore())).append(',')
                        .append(csv(sub.getOverrideReason())).append(',')
                        .append(csv("Operator")).append(',')
                        .append(csv(sub.getTimestamp())).append('\n');
                addEvidenceImage(zos, sub);
            }

            ZipEntry reportEntry = new ZipEntry("ocs_flagged_report.csv");
            zos.putNextEntry(reportEntry);
            zos.write(reportCsv.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        return exportZipPath.toAbsolutePath().toString();
    }
}
