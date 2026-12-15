package edu.icu;

import edu.icu.data.DatabaseManager;
import edu.icu.model.Student;
import edu.icu.service.ImageMatchService;
import edu.icu.service.ZipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LookupTest {
    @TempDir
    Path tempDir;

    private DatabaseManager db;

    @BeforeEach
    void importRosterZipIntoTemporaryDatabase() throws Exception {
        db = new DatabaseManager(tempDir.resolve("lookup.db").toString());
        ZipService zipService = new ZipService(db, tempDir.resolve("icu_data").toString());

        int importedCount = zipService.importRosterZip("sample_usb/roster.zip");

        assertEquals(12, importedCount);
        db.upsertStudent(new Student(
                "AbC-42", "Casey", "Capital", "casey.capital@university.edu", "CS101-A", ""
        ));
    }

    @Test
    void fullStudentIdReturnsCorrectStudent() {
        assertStudentFound("1001", "1001");
    }

    @Test
    void firstAndLastNameReturnEveryExactMatch() {
        addStudent("9001", "Alice", "Smith", "alice.smith2@university.edu");

        List<Student> found = db.findStudentsByIdentifier("Alice Smith");

        assertEquals(
                Set.of("1001", "9001"),
                Set.copyOf(found.stream().map(Student::getStudentId).toList())
        );
    }

    @Test
    void fullEmailReturnsCorrectStudent() {
        assertStudentFound("alice.smith@university.edu", "1001");
    }

    @Test
    void matchingCandidatesAreDisplayed() throws Exception {
        addStudent("9001", "Alice", "Smith", "alice.smith2@university.edu");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        var intake = Main.class.getDeclaredMethod(
                "handleStudentIntake", Scanner.class, DatabaseManager.class, ImageMatchService.class
        );
        intake.setAccessible(true);

        PrintStream originalOutput = System.out;
        try (PrintStream capturedOutput = new PrintStream(output, true, StandardCharsets.UTF_8);
             Scanner scanner = new Scanner("Alice Smith\n1\n\nn\n")) {
            System.setOut(capturedOutput);
            intake.invoke(null, scanner, db, new ImageMatchService());
        } finally {
            System.setOut(originalOutput);
        }

        String displayed = output.toString(StandardCharsets.UTF_8);
        assertTrue(displayed.contains("[1] [1001] Alice Smith"));
        assertTrue(displayed.contains("[2] [9001] Alice Smith"));
        assertTrue(displayed.contains("Select candidate number (1-2):"));
    }

    @Test
    void idFirstNameLastNameAndEmailMatchingIgnoreCapitalization() {
        assertStudentFound("abc-42", "AbC-42");
        assertStudentFound("bOB", "1002");
        assertStudentFound("jOHNSON", "1012");
        assertStudentFound("ALICE.SMITH@UNIVERSITY.EDU", "1001");
        assertStudentFound("aLiCe sMiTh", "1001");
    }

    @Test
    void unknownIdentifierReturnsNoStudents() {
        assertTrue(db.findStudentsByIdentifier("not-a-student").isEmpty());
    }

    @Test
    void blankIdentifiersReturnNoStudents() {
        assertTrue(db.findStudentsByIdentifier("").isEmpty());
        assertTrue(db.findStudentsByIdentifier("   ").isEmpty());
        assertTrue(db.findStudentsByIdentifier(null).isEmpty());
    }

    private void assertStudentFound(String query, String expectedStudentId) {
        List<Student> found = db.findStudentsByIdentifier(query);

        assertTrue(
                found.stream().anyMatch(student -> expectedStudentId.equals(student.getStudentId())),
                "Expected student " + expectedStudentId + " for query: " + query
        );
    }

    private void addStudent(String studentId, String firstName, String lastName, String email) {
        db.upsertStudent(new Student(studentId, firstName, lastName, email, "CS101-A", ""));
    }
}
