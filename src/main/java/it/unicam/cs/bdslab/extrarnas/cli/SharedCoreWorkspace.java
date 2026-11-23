package it.unicam.cs.bdslab.extrarnas.cli;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

/** A reservation outlives a killed JVM because docker exec can outlive its client. */
final class SharedCoreWorkspace implements AutoCloseable {
    private static final String JOB_PREFIX = ".extrarnas-job-";
    private final Path reservation;
    private boolean keep;

    private SharedCoreWorkspace(Path reservation) {
        this.reservation = reservation;
    }

    interface Startup {
        void attach(Path root, Path workspace, Path probe) throws IOException, InterruptedException;
    }

    static SharedCoreWorkspace open(Path base, Path output, Startup startup) throws IOException, InterruptedException {
        Path root = base.toRealPath();
        Path workspace = output.toRealPath();
        if (!Files.isDirectory(workspace) || workspace.equals(root) || !workspace.startsWith(root)) {
            throw new IOException("-o must be an existing directory strictly below --shared-core " + root);
        }
        try (var channel = FileChannel.open(root.resolve(".extrarnas-startup.lock"), CREATE, WRITE);
             var lock = channel.lock()) {
            try (var jobs = Files.newDirectoryStream(root, JOB_PREFIX + "*.lock")) {
                for (Path job : jobs) {
                    Path active;
                    try {
                        active = root.resolve(Files.readString(job));
                    } catch (java.nio.file.NoSuchFileException finished) {
                        continue;
                    }
                    if (workspace.startsWith(active) || active.startsWith(workspace)) {
                        throw new IOException("Workspace already reserved: " + active + " (" + job + ")");
                    }
                }
            }
            Path marker = Files.createTempFile(root, JOB_PREFIX, ".lock");
            try {
                Files.writeString(marker, root.relativize(workspace).toString());
                startup.attach(root, workspace, marker);
                return new SharedCoreWorkspace(marker);
            } catch (Exception e) {
                Files.deleteIfExists(marker);
                throw e;
            }
        }
    }

    void keepReservation() {
        keep = true;
    }

    @Override
    public void close() throws IOException {
        if (!keep) {
            Files.delete(reservation);
        }
    }
}
