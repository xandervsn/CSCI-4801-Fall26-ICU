package edu.icu.service;

import edu.icu.data.DatabaseManager;
import edu.icu.model.Student;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RosterImportTest {

    private static final String[][] STUDENTS = {
            {"1001", "Alice", "Smith", "alice.smith@university.edu", "CS101-A"},
            {"1002", "Bob", "Smith", "bob.smith@university.edu", "CS101-B"},
            {"1012", "Alice", "Johnson", "alice.johnson@university.edu", "CS101-B"}
    };

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Submitting a valid roster ZIP loads all students, and count accurately matches the number of students")
    void submittingValidRosterZipLoadsAllStudentsAndCountMatches() throws Exception {
        List<Student> stored = importRoster(STUDENTS);

        assertEquals(STUDENTS.length, stored.size());
        for (String[] expected : STUDENTS) {
            assertTrue(stored.stream().anyMatch(student ->
                            expected[0].equals(student.getStudentId())
                                    && expected[1].equals(student.getFirstName())
                                    && expected[2].equals(student.getLastName())
                                    && expected[3].equals(student.getEmail())),
                    "missing student " + expected[0]);
        }
    }

    @Test
    @DisplayName("The header line is not stored as a student")
    void headerLineIsNotStoredAsAStudent() throws Exception {
        List<Student> stored = importRoster(STUDENTS);

        assertEquals(STUDENTS.length, stored.size());
        for (Student student : stored) {
            assertNotEquals("student_id", student.getStudentId());
            assertNotEquals("first_name", student.getFirstName());
            assertNotEquals("last_name", student.getLastName());
            assertNotEquals("email", student.getEmail());
        }
    }

    @Test
    @DisplayName("The first student after the header is stored with the same id, name, and email as the file")
    void firstStudentAfterHeaderIsStoredWithSameIdNameAndEmail() throws Exception {
        String[] firstStudent = STUDENTS[0];
        List<Student> stored = importRoster(STUDENTS);

        Student match = null;
        for (Student student : stored) {
            if (firstStudent[0].equals(student.getStudentId())) {
                match = student;
                break;
            }
        }

        assertNotNull(match, "first student after the header was not stored");
        assertEquals(firstStudent[0], match.getStudentId());
        assertEquals(firstStudent[1], match.getFirstName());
        assertEquals(firstStudent[2], match.getLastName());
        assertEquals(firstStudent[3], match.getEmail());
    }

    private List<Student> importRoster(String[][] students) throws Exception {
        Path rosterZip = tempDir.resolve("roster.zip");
        writeValidRosterZip(rosterZip, students);

        Path databaseFile = tempDir.resolve("icu.db");
        DatabaseManager database = new DatabaseManager(databaseFile.toString());
        ZipService zipService = new ZipService(database, tempDir.resolve("icu_data").toString());

        int importedCount = zipService.importRosterZip(rosterZip.toString());
        assertEquals(students.length, importedCount);

        List<Student> stored = readStoredStudents(databaseFile);
        assertEquals(students.length, stored.size());
        return stored;
    }

    private static void writeValidRosterZip(Path zipPath, String[][] students) throws IOException {
        StringBuilder csv = new StringBuilder("student_id,first_name,last_name,email,section\n");
        for (String[] student : students) {
            csv.append(String.join(",", student)).append('\n');
        }

        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            zip.putNextEntry(new ZipEntry("roster.csv"));
            zip.write(csv.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String[] student : students) {
                zip.putNextEntry(new ZipEntry("photos/" + student[0] + ".jpg"));
                zip.write(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
                zip.closeEntry();
            }
        }
    }

    private static List<Student> readStoredStudents(Path databaseFile) throws Exception {
        List<Student> students = new ArrayList<>();
        String url = "jdbc:sqlite:" + databaseFile;
        try (Connection connection = DriverManager.getConnection(url);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT student_id, first_name, last_name, email, section, ref_image_path FROM students ORDER BY student_id")) {
            while (rows.next()) {
                students.add(new Student(
                        rows.getString("student_id"),
                        rows.getString("first_name"),
                        rows.getString("last_name"),
                        rows.getString("email"),
                        rows.getString("section"),
                        rows.getString("ref_image_path")
                ));
            }
        }
        return students;
    }
}
