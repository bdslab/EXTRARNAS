package it.unicam.cs.bdslab.extrarnas.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SharedCoreWorkspaceTest {
    @TempDir Path temp;

    private SharedCoreWorkspace reserve(Path base, Path job) throws Exception {
        return SharedCoreWorkspace.open(base, job, (root, output, marker) ->
                assertEquals(output, root.resolve(Files.readString(marker))));
    }

    @Test
    void onlyDisjointWorkspacesCanRunTogether() throws Exception {
        Path parent = Files.createDirectory(temp.resolve("study"));
        Path job = Files.createDirectory(parent.resolve("first"));
        Path sibling = Files.createDirectory(parent.resolve("second"));
        try (var first = reserve(temp, job); var second = reserve(temp, sibling)) {
            assertThrows(IOException.class, () -> reserve(temp, job));
            assertThrows(IOException.class, () -> reserve(temp, parent));
            assertThrows(IOException.class, () -> reserve(temp, Files.createDirectory(job.resolve("nested"))));
        }
        reserve(temp, parent).close();
    }

    @Test
    void rejectsInvalidRootsAndReleasesOnStartupFailure() throws Exception {
        Path root = Files.createDirectory(temp.resolve("jobs"));
        Path job = Files.createDirectory(root.resolve("one"));
        assertThrows(IOException.class, () -> reserve(root, root));
        assertThrows(IOException.class, () -> reserve(root, temp));
        assertThrows(IOException.class, () -> SharedCoreWorkspace.open(root, job,
                (a, b, c) -> { throw new IOException("Docker unavailable"); }));
        reserve(root, job).close();
    }

    @Test
    void unknownDockerCompletionKeepsReservation() throws Exception {
        Path job = Files.createDirectory(temp.resolve("one"));
        try (var active = reserve(temp, job)) {
            active.keepReservation();
        }
        assertThrows(IOException.class, () -> reserve(temp, job));
    }
}
