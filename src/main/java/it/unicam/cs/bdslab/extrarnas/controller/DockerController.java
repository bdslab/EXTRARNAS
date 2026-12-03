package it.unicam.cs.bdslab.extrarnas.controller;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.BuildImageResultCallback;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.model.*;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientBuilder;
import com.github.dockerjava.core.command.ExecStartResultCallback;
import com.github.dockerjava.transport.DockerHttpClient;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import it.unicam.cs.bdslab.extrarnas.models.StructureInfo;
import it.unicam.cs.bdslab.extrarnas.models.CsvPreprocessingResult;
import it.unicam.cs.bdslab.extrarnas.models.CsvRowResult;
import org.biojava.nbio.structure.Structure;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DockerController {

    public static final Logger logger = Logger.getLogger(DockerController.class.getName());

    private static DockerController instance = new DockerController();

    private String containerId;
    private String containerWorkspace = "/data";
    public static final String SHARED_CORE = "extrarnas-cli-shared-core";
    private static final String ROOT_LABEL = "org.extrarnas.shared-root";
    private final DockerClient dockerClient;
    private final String preprocessingPath = "/data/preprocessed";
    private final String mappingsPath = "/data/mappings";
    private final String bundlesPath = "/data/bundles";
    private Path sharedFolder;
    private final BioJavaController bioJavaController = BioJavaController.getInstance();

    private DockerController() {
        DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();

        DockerHttpClient httpClient = new ZerodepDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .build();

        dockerClient = DockerClientBuilder.getInstance(config)
                .withDockerHttpClient(httpClient)
                .build();
    }

    public int buildDockerContainerBy(File dockerContext, String imageName, String imageTag, String containerName, Path sharedFolder) throws IOException, InterruptedException {
        this.sharedFolder = sharedFolder;
        this.containerWorkspace = "/data";
        String imageReference = imageName + ":" + imageTag;
        ensureImage(dockerContext, imageReference);

        // Define shared folder (host and container paths)
        String hostSharedFolder = new File(sharedFolder.toUri()).getAbsolutePath();  // Ensure it exists
        String containerSharedFolder = "/data";

        HostConfig hostConfig = HostConfig.newHostConfig()
                .withAutoRemove(true)
                .withBinds(new Bind(hostSharedFolder, new Volume(containerSharedFolder)) // ./shared → /data
                );


        logger.info("Creating Docker container " + containerName + " from image " + imageReference);
        containerId = dockerClient.createContainerCmd(imageReference).withName(containerName).withHostConfig(hostConfig).exec().getId();

        // Start the container
        dockerClient.startContainerCmd(containerId).exec();
        logger.info("Container started: " + containerId);

        // --- ensure /data/preprocessed inside the container (not on host explicitly) ---
        makeDirInContainer(containerId, preprocessingPath);

        // mappings folder
        makeDirInContainer(containerId, mappingsPath);

        // bundles folder
        makeDirInContainer(containerId, bundlesPath);

        return 1;
    }

    private void ensureImage(File dockerContext, String imageReference) {
        // Build the image
        List<Image> images = dockerClient.listImagesCmd().exec();
        boolean imageExists = false;
        for (Image image : images) {
            if (!imageExists) {
                String[] tags = image.getRepoTags();
                if (tags != null) {
                    for (String tag : tags) {
                        if (imageReference.equals(tag)) {
                            imageExists = true;
                            logger.info("Docker image " + imageReference + " found with ID " + image.getId());
                            break;
                        }
                    }
                }
            }
        }

        if (!imageExists) {
            logger.info("Docker image " + imageReference + " was not found; building it from " + dockerContext);
            String imageId = dockerClient.buildImageCmd(dockerContext)
                    .withTags(Set.of(imageReference))
                    .exec(new BuildImageResultCallback())
                    .awaitImageId();
            logger.info("Built Docker image " + imageReference + " with ID " + imageId);
        }

    }

    /** Caller holds the root's inter-process startup lock. */
    public void attachSharedCore(File context, String image, Path root, Path workspace,
                                 Path mountProbe) throws IOException, InterruptedException {
        this.sharedFolder = workspace;
        this.containerWorkspace = "/data/" + root.relativize(workspace).toString().replace(File.separatorChar, '/');
        String rootKey = root.toUri().normalize().toString();
        ensureImage(context, image);
        var imageId = dockerClient.inspectImageCmd(image).exec().getId();
        try {
            containerId = dockerClient.inspectContainerCmd(SHARED_CORE).exec().getId();
        } catch (NotFoundException missing) {
            var config = HostConfig.newHostConfig()
                    .withBinds(new Bind(root.toString(), new Volume("/data")));
            containerId = dockerClient.createContainerCmd(imageId).withName(SHARED_CORE)
                    .withLabels(Map.of(ROOT_LABEL, rootKey)).withHostConfig(config).exec().getId();
        }
        var info = dockerClient.inspectContainerCmd(containerId).exec();
        if (!imageId.equals(info.getImageId()) || info.getConfig().getLabels() == null
                || !rootKey.equals(info.getConfig().getLabels().get(ROOT_LABEL))) {
            throw new IOException(SHARED_CORE + " already exists with a different image or workspace root");
        }
        if (!Boolean.TRUE.equals(info.getState().getRunning())) {
            dockerClient.startContainerCmd(containerId).exec();
        }
        // Verify the live bind even when Docker Desktop translates the host path.
        execCore("test", "-f", "/data/" + mountProbe.getFileName());
        Files.createDirectories(workspace.resolve("preprocessed"));
        logger.info("Using " + SHARED_CORE + " (" + containerId + ") for " + workspace);
    }

    private boolean unconfirmedExec;

    public boolean hasUnconfirmedExec() {
        return unconfirmedExec;
    }

    private void execCore(String... command) throws InterruptedException {
        var execId = dockerClient.execCreateCmd(containerId).withAttachStdout(true)
                .withAttachStderr(true).withCmd(command).exec().getId();
        if (unconfirmedExec) {
            throw new IllegalStateException("Previous Docker command has unconfirmed completion");
        }
        unconfirmedExec = !containerWorkspace.equals("/data");
        dockerClient.execStartCmd(execId).exec(new ExecStartResultCallback(System.out, System.err)).awaitCompletion();
        if (!unconfirmedExec) {
            return;
        }
        Long status = dockerClient.inspectExecCmd(execId).exec().getExitCodeLong();
        unconfirmedExec = status == null;
        if (!Long.valueOf(0).equals(status)) {
            throw new IllegalStateException("Docker command in " + containerWorkspace + " exited with " + status);
        }
    }

    private void makeDirInContainer(String containerId, String dir) throws InterruptedException {
        String[] mkdirCmd = {"mkdir", "-p", dir};
        ExecCreateCmdResponse execCreate = dockerClient.execCreateCmd(containerId)
                .withAttachStdout(true)
                .withAttachStderr(true)
                .withCmd(mkdirCmd)
                .exec();

        dockerClient.execStartCmd(execCreate.getId())
                .exec(new ExecStartResultCallback(System.out, System.err))
                .awaitCompletion();

        logger.info("Ensured directory exists in container: " + dir);
    }

    /**
     * Reads the single CSV and processes potentially many PDB rows.
     * CSV: col0 = PDB ID, col1 = auth chain filter (e.g., "A;B"), col2 = model filter
     * (e.g., "1;2" or "*"). Output: one PDB and one mmCIF file per retained model and chain.
     */
    private List<CsvRowResult> processCsvAndFilterPdbs(Path csvFile,
                                                       CsvPreprocessingListener listener) throws IOException {
        var preprocessedFolder = sharedFolder.resolve("preprocessed");
        prepareBeemWorkingDirectories();
        int ok = 0;
        List<String> failed = new ArrayList<>();
        List<CsvRowResult> rowResults = new ArrayList<>();
        List<CsvInputRow> inputRows = readCsvRows(csvFile);
        int totalRows = inputRows.size();

        for (int rowIndex = 0; rowIndex < totalRows; rowIndex++) {
            CsvInputRow inputRow = inputRows.get(rowIndex);
            String pdbID = inputRow.pdbId();
            String chain = inputRow.chainFilter();
            String model = inputRow.modelFilter();
            listener.onRowStarted(pdbID, chain, model, rowIndex + 1, totalRows);
            logger.info("Processing structure " + pdbID + " with requested auth chain filter: "
                    + chain + " and model filter: " + model);

            // Host path for reading (bind of /data)
            Path fileToFilter = sharedFolder.resolve(pdbID + ".cif");
            var isPDB = false;

            if (Files.exists(sharedFolder.resolve(pdbID + ".pdb"))) {
                logger.info("Structure " + pdbID + " found as PDB in shared folder, using local PDB file");
                isPDB = true;
                fileToFilter = sharedFolder.resolve(pdbID + ".pdb");
            } else {
                try {
                    Path cifPath = fileToFilter;
                    if (!Files.exists(fileToFilter)) {
                        logger.info("Structure " + pdbID + " does not exist as mmCIF file, downloading...");
                        cifPath = bioJavaController.downloadCIF(pdbID, String.valueOf(sharedFolder));
                    }
                    if (!Files.exists(cifPath)) {
                        logger.info("Structure " + pdbID + " does not exist as mmCIF file");
                        bioJavaController.downloadPDB(pdbID, String.valueOf(sharedFolder));
                        isPDB = true;
                    } else {
                        this.beem(pdbID + ".cif");
                        this.moveFiles(pdbID);
                    }
                } catch (Exception e) {
                    logger.log(Level.SEVERE, "Download or BeEM conversion failed for " + pdbID
                            + " (auth chain filter " + chain + ")", e);
                    failed.add(pdbID + "," + chain + " -> download/beem: " + e.getMessage());
                    CsvRowResult result = CsvRowResult.failure(pdbID, chain, model, e.getMessage());
                    rowResults.add(result);
                    notifyRowCompleted(listener, result, rowIndex + 1, totalRows);
                    continue;
                }
            }
            // preprocessing
            try {
                if (isPDB) {
                    filterPDB(chain, model, pdbID, preprocessedFolder, fileToFilter);
                } else {
                    filterCIF(chain, model, pdbID, preprocessedFolder);
                }
                ok++;
                CsvRowResult result = CsvRowResult.success(pdbID, chain, model);
                rowResults.add(result);
                notifyRowCompleted(listener, result, rowIndex + 1, totalRows);
            } catch (Exception e) {
                logger.log(Level.SEVERE, "Failed processing CSV row '" + inputRow.sourceLine() + "'", e);
                failed.add(pdbID + "," + chain + " -> " + e.getMessage());
                CsvRowResult result = CsvRowResult.failure(pdbID, chain, model, e.getMessage());
                rowResults.add(result);
                notifyRowCompleted(listener, result, rowIndex + 1, totalRows);
            }
        }

        // DELETE bundles and mappings directories after processing
        deleteDirectoryRecursively(sharedFolder.resolve("bundles"));
        deleteDirectoryRecursively(sharedFolder.resolve("mappings"));

        logger.info("Preprocessing completed: " + ok + " succeeded, " + failed.size() + " failed.");
        if (!failed.isEmpty()) {
            logger.severe("Structures that could not be loaded:");
            for (String f : failed) logger.severe("  " + f);
        }
        return List.copyOf(rowResults);
    }

    private List<CsvInputRow> readCsvRows(Path csvFile) throws IOException {
        List<CsvInputRow> rows = new ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(csvFile, StandardCharsets.UTF_8)) {
            String line;
            boolean headerSkipped = false;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                if (!headerSkipped && looksLikeHeader(line)) {
                    headerSkipped = true;
                    continue;
                }

                String[] cols = parseRow(line);
                if (cols.length < 2 || cols[0].isBlank() || cols[1].isBlank()) {
                    logger.severe("Skipping invalid CSV row: " + line);
                    continue;
                }
                String model = cols.length >= 3 && !cols[2].isBlank() ? cols[2].trim() : "1";
                rows.add(new CsvInputRow(cols[0].trim(), cols[1].trim(), model, line));
            }
        }
        return rows;
    }

    private void notifyRowCompleted(CsvPreprocessingListener listener, CsvRowResult result,
                                    int completedRows, int totalRows) {
        List<StructureInfo> workspaceStructures;
        try {
            workspaceStructures = listPreprocessedStructures(sharedFolder);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not refresh the preprocessed workspace after "
                    + result.pdbId() + " auth chain filter " + result.chainFilter()
                    + " model filter " + result.modelFilter(), e);
            workspaceStructures = List.of();
        }
        listener.onRowCompleted(result, completedRows, totalRows, workspaceStructures);
    }

    private record CsvInputRow(String pdbId, String chainFilter, String modelFilter, String sourceLine) {
    }

    private static String[] parseRow(String line) {
        // Simple CSV split; swap with a CSV library if quoting/commas are expected.
        return line.split(",", -1);
    }

    private static boolean looksLikeHeader(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.contains("id") || lower.contains("chain") || lower.contains("model");
    }

    public CsvPreprocessingResult preprocessCsvAndCollectStructures(Path sharedFolder, Path csvFile,
                                                                    CsvPreprocessingListener listener) throws IOException {
        Objects.requireNonNull(sharedFolder, "sharedFolder");
        Objects.requireNonNull(csvFile, "csvFile");
        Objects.requireNonNull(listener, "listener");

        if (!Files.isRegularFile(csvFile)) {
            throw new IOException("CSV file not found: " + csvFile);
        }

        this.sharedFolder = sharedFolder;
        List<CsvRowResult> rowResults = processCsvAndFilterPdbs(csvFile, listener);
        List<StructureInfo> workspaceStructures = listPreprocessedStructures(sharedFolder);
        return new CsvPreprocessingResult(workspaceStructures, rowResults);
    }

    public List<StructureInfo> listPreprocessedStructures(Path sharedFolder) throws IOException {
        Objects.requireNonNull(sharedFolder, "sharedFolder");
        return PreprocessedStructureStore.list(sharedFolder.resolve("preprocessed"));
    }

    public void deletePreprocessedStructure(Path sharedFolder, StructureInfo structure) throws IOException {
        Objects.requireNonNull(sharedFolder, "sharedFolder");
        Objects.requireNonNull(structure, "structure");
        PreprocessedStructureStore.delete(sharedFolder.resolve("preprocessed"), structure);
        logger.info("Deleted preprocessed PDB and mmCIF files for "
                + structure.getName() + " auth chain " + structure.getChain());
    }

    /**
     * Stop a container by name or ID.
     *
     * @param containerNameOrId e.g. "my-container" or a container ID/prefix
     * @param timeoutSeconds    null to use daemon default; otherwise grace period before SIGKILL
     * @return true if a stop was issued and the exit status looked OK; false otherwise
     */
    public boolean stopContainerByNameOrId(String containerNameOrId, Integer timeoutSeconds) {
        Objects.requireNonNull(containerNameOrId, "containerNameOrId");
        if (!this.isContainerRunning(containerNameOrId))
            return true;
        // 1) Try Docker Java API first
        try {
            // resolve the container ID by name or ID/prefix
            String resolvedId = resolveContainerId(containerNameOrId);
            if (resolvedId != null) {
                var cmd = dockerClient.stopContainerCmd(resolvedId);
                if (timeoutSeconds != null) {
                    try {
                        cmd.withTimeout(timeoutSeconds);
                    } catch (Throwable ignored) {
                        // older docker-java may not have withTimeout; ignore
                    }
                }
                cmd.exec();
                logger.info("Stopped container via API: " + resolvedId);
                return true;
            } else
                logger.severe("Container not found via API: " + containerNameOrId);
        } catch (Exception apiErr) {
            logger.log(Level.WARNING, "Docker API stop failed for " + containerNameOrId
                    + "; attempting the Docker CLI fallback", apiErr);
        }

        // 2) Fallback to CLI: docker stop <nameOrId>
        try {
            ProcessBuilder pb = new ProcessBuilder("docker", "stop",
                    timeoutSeconds != null ? String.format("--time=%d", timeoutSeconds) : "",
                    containerNameOrId);
            // remove empty arg if no timeout
            pb.command().removeIf(String::isBlank);
            Process p = pb.inheritIO().start();
            int code = p.waitFor();
            if (code == 0) {
                logger.info("Stopped container via CLI: " + containerNameOrId);
                return true;
            } else
                logger.severe("Docker CLI stop failed for " + containerNameOrId
                        + " with exit code " + code);
        } catch (InterruptedException cliErr) {
            Thread.currentThread().interrupt();
            logger.log(Level.SEVERE, "Interrupted while stopping Docker container " + containerNameOrId, cliErr);
        } catch (IOException cliErr) {
            logger.log(Level.SEVERE, "Docker CLI stop failed for " + containerNameOrId, cliErr);
        }

        return false;
    }

    /**
     * Resolve a container ID from a name or ID/prefix.
     */
    private String resolveContainerId(String nameOrId) {
        // Try direct inspect (works for ID or full name)
        try {
            String resolvedId = dockerClient.inspectContainerCmd(nameOrId).exec().getId();
            logger.info("Resolved Docker container " + nameOrId + " to ID " + resolvedId);
            return resolvedId;
        } catch (Exception ignored) {
            // not directly resolvable; try listing
        }

        // Names in docker-java come with a leading "/" (e.g. "/my-container")
        String wanted = nameOrId.startsWith("/") ? nameOrId : "/" + nameOrId;

        return dockerClient.listContainersCmd()
                .withShowAll(true)
                .exec()
                .stream()
                .filter(c ->
                        // match by exact name
                        Arrays.asList(Optional.ofNullable(c.getNames()).orElse(new String[0])).contains(wanted)
                                // or by ID prefix
                                || c.getId().startsWith(nameOrId))
                .map(Container::getId)
                .findFirst()
                .orElse(null);
    }

    public boolean isContainerRunning(String containerName) {
        String containerId = resolveContainerId(containerName);
        if (containerId == null) {
            logger.severe("Container not found: " + containerName);
            return false;
        }

        try {
            return dockerClient.inspectContainerCmd(containerId)
                    .exec()
                    .getState()
                    .getRunning();
        } catch (Exception e) {
            logger.severe("Failed to inspect container: " + containerName);
            return false;
        }
    }

    private void runToolInInstallDirectory(String tool, String script) throws InterruptedException {
        // The lock follows the process in Docker, including if its Java client exits.
        if (!containerWorkspace.equals("/data")) {
            script = "exec 9>/tmp/extrarnas-" + tool + ".lock; flock -x 9 || exit 1; " + script;
        }
        runTool(script);
    }

    private void runTool(String script, String... arguments) throws InterruptedException {
        String setup = "workspace=$1; ";
        if (!containerWorkspace.equals("/data")) {
            setup += "set -eo pipefail; shopt -s nullglob; tmp=$(mktemp -d); "
                    + "trap 'rm -rf -- \"$tmp\"' EXIT; export TMPDIR=$tmp; cd \"$tmp\"; ";
        }
        List<String> command = new ArrayList<>(List.of("bash", "-c", setup + script,
                "extrarnas", containerWorkspace));
        Collections.addAll(command, arguments);
        execCore(command.toArray(String[]::new));
    }

    // Prefer case-qualified inputs over their unqualified copies.
    private static final String ANNOTATION_INPUT_FILTER = """
            annotation_name='^([^_]+)_([1-9][0-9]*)(-upper|-lower(-[1-9][0-9]*)*)?_(.+)$'
            declare -A superseded=()
            for pdb in "$workspace/preprocessed"/*.pdb; do
                [[ -f $pdb && -f ${pdb%.pdb}.cif ]] || continue
                stem=${pdb##*/}
                stem=${stem%.pdb}
                if [[ $stem =~ $annotation_name && -n ${BASH_REMATCH[3]} ]]; then
                    pdb_id=${BASH_REMATCH[1]}
                    model=${BASH_REMATCH[2]}
                    chain=${BASH_REMATCH[5]}
                    superseded["${pdb_id^^}_${model}_${chain}"]=1
                fi
            done
            annotation_input() {
                local stem=${1##*/}
                stem=${stem%.*}
                [[ -f $1 && $stem =~ $annotation_name ]] || return 1
                local pdb_id=${BASH_REMATCH[1]}
                local key="${pdb_id^^}_${stem#*_}"
                [[ -z ${superseded[$key]} ]]
            }
            """;

    public void rnaView() throws InterruptedException {
        String shellCmd = "mkdir -p \"$workspace\"/rnaview-output && "
                + "cd /home/RNAView/bin && "
                + "for file in \"$workspace/preprocessed\"/*.pdb; do annotation_input \"$file\" || continue; "
                + "filename=$(basename \"$file\"); "
                + "prefix=\"${filename%.*}\"; "
                + "./rnaview \"$file\"; "
                + "find \"$workspace/preprocessed\" -maxdepth 1 -type f -name \"${prefix}.*\" "
                + "! -name \"${prefix}.pdb\" ! -name \"${prefix}.cif\" "
                + "-newer \"$file\" -exec mv {} \"$workspace\"/rnaview-output/ \\;; "
                + "done";

        runToolInInstallDirectory("rnaView", ANNOTATION_INPUT_FILTER + shellCmd);
    }

    public void rnapolisAnnotator() throws InterruptedException {
        String shellCmd =
                "mkdir -p \"$workspace\"/rnapolis-output && " +
                        "for file in \"$workspace/preprocessed\"/*.pdb; do annotation_input \"$file\" || continue; " +
                        "    filename=$(basename \"$file\"); " +
                        "    name=\"${filename%.*}\"; " +
                        "    annotator -e \"$file\" | sed 's/^[ \t]*//' > \"$workspace/rnapolis-output/${name}.3db\"; " +
                        "done";

        runTool(ANNOTATION_INPUT_FILTER + shellCmd);
    }
    
    public void baRNAba() throws InterruptedException {
        // Barnaba reports resSeq without the PDB insertion code.
        String shellCmd = """
                set -e
                shopt -s nullglob
                scratch=$(mktemp -d)
                (
                    trap 'rm -rf -- "$scratch"' EXIT
                    cd "$scratch"
                    mkdir -p "$workspace/barnaba-output"
                    for file in "$workspace/preprocessed"/*.pdb; do
                        annotation_input "$file" || continue
                        filename=${file##*/}
                        input=${filename%.pdb}.compact.pdb
                        : > residue-map
                        awk '
                            /^(ATOM  |HETATM)/ {
                                residue = substr($0, 22, 6)
                                if (residue != previous) {
                                    if (++indexNumber > 9999) exit 1
                                    previous = residue
                                    insertion = substr(residue, 6, 1)
                                    printf "# residue-map %d %d %s\\n", indexNumber, substr(residue, 2, 4), insertion > "residue-map"
                                }
                                $0 = substr($0, 1, 22) sprintf("%4d ", indexNumber) substr($0, 28)
                            }
                            { print }
                        ' "$file" > "$input"
                        /home/barnaba/bin/barnaba ANNOTATE --pdb "$input" 2> barnaba.err
                        for kind in pairing stacking; do
                            cat residue-map barnaba.err "outfile.ANNOTATE.$kind.out" > "$input.ANNOTATE.$kind.out"
                            mv "$input.ANNOTATE.$kind.out" "$workspace/barnaba-output/"
                            rm "outfile.ANNOTATE.$kind.out"
                        done
                    done
                )
                """;

        runTool(ANNOTATION_INPUT_FILTER + shellCmd);
    }

    public void bpnet() throws InterruptedException {
        String shellCmd = "mkdir -p \"$workspace\"/bpnet-output && "
                + "cd /home/bpnet/bin && "
                + "for file in \"$workspace/preprocessed\"/*.pdb; do annotation_input \"$file\" || continue; "
                + "  filename=$(basename \"$file\"); "
                + "  prefix=\"${filename%.*}\"; "
                + "  tmpdir=$(mktemp -d /tmp/bpnetXXXXXX); "
                + "  cp \"$file\" \"$tmpdir/\"; "
                + "  ./bpnet.linux \"$tmpdir/$filename\"; "
                + "  for output in \"$tmpdir\"/*; do "
                + "    outname=$(basename \"$output\"); "
                + "    [ \"$outname\" = \"$filename\" ] && continue; "
                + "    mv \"$output\" \"$workspace/bpnet-output/${prefix}.$outname\"; "
                + "  done; "
                + "  rm -rf \"$tmpdir\"; "
                + "done";


        runToolInInstallDirectory("bpnet", ANNOTATION_INPUT_FILTER + shellCmd);
    }

    public void fr3d() throws InterruptedException {
        String shellCmd =
                "cd /home/fr3d-python/fr3d/classifiers/ && " +
                        "mkdir -p \"$workspace/fr3d-output\" && " +
                        "for file in \"$workspace/preprocessed\"/*.cif; do " +
                        "  annotation_input \"$file\" || continue; " +
                        "  python NA_pairwise_interactions.py -o \"$workspace/fr3d-output\" -f txt " +
                        "    --input \"$workspace/preprocessed\" \"${file##*/}\" || exit 1; " +
                        "done";

        runToolInInstallDirectory("fr3d", ANNOTATION_INPUT_FILTER + shellCmd);
    }

    public void x3dnaBy(String containerName) throws InterruptedException, IOException {
        String shellCmd =
                "set -e; cd /data; mkdir -p x3dna-output; mkdir -p x3dna-tmp; cd x3dna-tmp;" +
                        "for file in " + preprocessingPath + "/*.pdb; do annotation_input \"$file\" || continue; " +
                        "  filename=$(basename \"$file\"); " +
                        "  prefix=\"${filename%.*}\"; " +
                        // EXAMPLE x3dna-dssr -i=/data/1YMO.pdb --pair-only --json -o=ex.json
                        "  x3dna-dssr -i=\"$file\" --pair-only --json -o=\"${prefix}_dssr.json\"; " +
                        "  mv \"${prefix}_dssr.json\" /data/x3dna-output/; " +
                        "done; " +
                "cd ..; rm -rf x3dna-tmp";

        new ProcessBuilder("docker", "exec", containerName, "bash", "-c", "workspace=/data; " + ANNOTATION_INPUT_FILTER + shellCmd)
                .inheritIO().start().waitFor();
    }

    public void mcAnnotate() throws InterruptedException {
        String shellCmd =
                "mkdir -p \"$workspace\"/mc-annotate-output && " +
                        "for file in \"$workspace/preprocessed\"/*.pdb; do annotation_input \"$file\" || continue; " +
                        "filename=$(basename \"$file\"); " +
                        "/home/MC-Annotate/MC-Annotate \"$file\" > \"$workspace\"/mc-annotate-output/${filename%.*}.txt; " +
                        "done";
        runTool(ANNOTATION_INPUT_FILTER + shellCmd);
    }

    public void beem(String cifFile) throws InterruptedException {
        logger.info("Running BeEM conversion from mmCIF to bundled PDB files: " + cifFile);
        // call BeEM
        String shellCmd = "cd \"$workspace\" && /home/BeEM/BeEM \"$2\" -outfmt=1";

        runTool(shellCmd, cifFile);
    }

    private Path findMappingFile(String pdbID) throws IOException {
        // BeEM writes"<pdb>-chain-id-mapping.txt"; do not assume casing
        String suffix = "-chain-id-mapping.txt";
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(sharedFolder, "*" + suffix)) {
            for (Path p : ds) {
                String fn = p.getFileName().toString();
                String base = fn.substring(0, fn.length() - suffix.length());
                if (base.equalsIgnoreCase(pdbID)) {
                    return p;
                }
            }
        }
        return null;
    }


    /**
     * Takes the PDB ID related to the CIF file and saves mappings and bundles under mappingsPath and bundlesPath.
     *
     * @param pdbID pdb id
     */
    private void moveFiles(String pdbID) throws Exception {
        // Each CSV import may remove these temporary directories when it completes.
        // Recreate them defensively before moving the output of a new BeEM conversion.
        prepareBeemWorkingDirectories();
        var originalMappingPath = findMappingFile(pdbID);
        if (originalMappingPath == null) {
            throw new FileNotFoundException(
                    "Mapping BeEM not found for " + pdbID + " in " + sharedFolder);
        }
        var formattedMappingPath = originalMappingPath.getParent().resolve(pdbID + "-pdb-mapping.csv");
        // reformat mapping
        var conversion = BeemMappingParser.convertToCsv(originalMappingPath, formattedMappingPath);
        logger.info("Converted BeEM mapping for " + pdbID + ": "
                + conversion.mappingCount() + " chain mappings across "
                + conversion.bundlePaths().size() + " bundles");
        // move bundles using mapping
        for (var b : conversion.bundlePaths()) {
            if (!Files.isRegularFile(b)) {
                throw new FileNotFoundException("BeEM bundle listed in the mapping was not created: " + b);
            }
            var target = sharedFolder.resolve("bundles").resolve(b.getFileName());
            Files.move(b, target, StandardCopyOption.REPLACE_EXISTING);
            logger.info("Moved BeEM bundle for " + pdbID + ": " + b.getFileName() + " -> " + target);
        }
        // move mapping
        var targetMapping = sharedFolder.resolve("mappings").resolve(formattedMappingPath.getFileName());
        Files.move(formattedMappingPath, targetMapping, StandardCopyOption.REPLACE_EXISTING);
        Files.delete(originalMappingPath);
        logger.info("Stored converted BeEM mapping for " + pdbID + ": " + targetMapping);
        logger.info("Removed original BeEM text mapping after successful conversion: " + originalMappingPath);
    }

    private void prepareBeemWorkingDirectories() throws IOException {
        Path bundlesDirectory = sharedFolder.resolve("bundles");
        Path mappingsDirectory = sharedFolder.resolve("mappings");
        Files.createDirectories(bundlesDirectory);
        Files.createDirectories(mappingsDirectory);
        logger.info("BeEM working directories are ready: bundles=" + bundlesDirectory
                + ", mappings=" + mappingsDirectory);
    }

    public static DockerController getInstance() {
        if (instance == null) instance = new DockerController();
        return instance;
    }

    private void filterPDB(String chain, String model, String pdbID, Path preprocessedFolder, Path src) throws Exception {
        logger.info("Filtering local PDB structure " + pdbID + " from " + src
                + " using auth chain filter " + chain);
        var filteredFiles = bioJavaController.filterByModelAndChain(src, chain, model);

        if (filteredFiles.isEmpty()) {
            throw new IOException("No RNA chains matched auth chain filter " + chain
                    + " in PDB structure " + pdbID);
        }

        for (var f : filteredFiles) {
            save(f.structure(), preprocessedFolder, pdbID, f.model(), f.caseConflict());
        }
        logger.info("Completed PDB filtering for " + pdbID + "; saved "
                + filteredFiles.size() + " RNA chains");
    }

    private void filterCIF(String chain, String model, String pdbID, Path preprocessedFolder) throws Exception {
        var mapping = sharedFolder.resolve("mappings").resolve(pdbID + "-pdb-mapping.csv");
        var bundles = sharedFolder.resolve("bundles");

        Set<String> requestedAuthChains = parseRequestedAuthChains(chain);
        List<BeemMappingParser.Entry> allMappings = BeemMappingParser.readCsv(mapping);
        Set<String> caseConflicts = PreprocessedStructureName.caseConflicts(
                allMappings.stream().map(BeemMappingParser.Entry::originalChainId).toList());
        List<BeemMappingParser.Entry> selectedMappings =
                BeemMappingParser.selectByOriginalAuthChains(allMappings, requestedAuthChains);

        if (requestedAuthChains != null) {
            Set<String> mappedAuthChains = new HashSet<>();
            selectedMappings.forEach(entry -> mappedAuthChains.add(entry.originalChainId()));
            Set<String> missingAuthChains = new LinkedHashSet<>(requestedAuthChains);
            missingAuthChains.removeAll(mappedAuthChains);
            if (!missingAuthChains.isEmpty()) {
                throw new IOException("Requested auth chains are absent from the BeEM mapping for "
                        + pdbID + ": " + missingAuthChains);
            }
        }

        if (selectedMappings.isEmpty()) {
            throw new IOException("No BeEM chain mappings selected for " + pdbID
                    + " using auth chain filter " + chain);
        }

        Map<String, List<BeemMappingParser.Entry>> mappingsByBundle = new LinkedHashMap<>();
        for (var entry : selectedMappings) {
            mappingsByBundle.computeIfAbsent(entry.bundleFile(), ignored -> new ArrayList<>()).add(entry);
        }
        logger.info("Selected " + selectedMappings.size() + " of " + allMappings.size()
                + " BeEM chain mappings for " + pdbID + " across " + mappingsByBundle.size()
                + " bundles using auth chain filter " + chain);

        Set<String> savedAuthChains = new LinkedHashSet<>();
        for (var bundleEntry : mappingsByBundle.entrySet()) {
            String bundle = bundleEntry.getKey();
            List<BeemMappingParser.Entry> bundleMappings = bundleEntry.getValue();
            String newChains = bundleMappings.stream()
                    .map(BeemMappingParser.Entry::newChainId)
                    .reduce((left, right) -> left + ";" + right)
                    .orElseThrow();
            Map<String, String> originalChainByNewChain = new HashMap<>();
            bundleMappings.forEach(entry -> originalChainByNewChain.put(
                    entry.newChainId(), entry.originalChainId()));

            var bundlePath = bundles.resolve(bundle);
            if (!Files.isRegularFile(bundlePath)) {
                throw new FileNotFoundException("BeEM bundle is missing for " + pdbID + ": " + bundlePath);
            }

            String selectedDescription = bundleMappings.stream()
                    .map(entry -> entry.originalChainId() + "->" + entry.newChainId())
                    .reduce((left, right) -> left + ", " + right)
                    .orElse("");
            logger.info("Filtering BeEM bundle " + bundle + " for " + pdbID
                    + " with auth->bundle chain mappings: " + selectedDescription);

            var filteredFiles = bioJavaController.filterByModelAndChain(bundlePath, newChains, model);
            logger.info("BioJava retained " + filteredFiles.size() + " RNA chains from bundle "
                    + bundle + " for " + pdbID);

            for (var filtered : filteredFiles) {
                var structure = filtered.structure();
                var filteredChain = structure.getChains().getFirst();
                String newChainId = filteredChain.getName();
                String originalAuthChain = originalChainByNewChain.get(newChainId);
                if (originalAuthChain == null) {
                    newChainId = filteredChain.getId();
                    originalAuthChain = originalChainByNewChain.get(newChainId);
                }
                if (originalAuthChain == null) {
                    throw new IOException("BioJava returned an unmapped chain from bundle " + bundle
                            + " for " + pdbID + ": name=" + filteredChain.getName()
                            + ", id=" + filteredChain.getId());
                }

                save(structure, preprocessedFolder, pdbID, originalAuthChain, newChainId, bundle,
                        filtered.model(), caseConflicts.contains(originalAuthChain));
                savedAuthChains.add(originalAuthChain);
            }
        }

        if (requestedAuthChains == null) {
            if (savedAuthChains.isEmpty()) {
                throw new IOException("No RNA chains were retained from any BeEM bundle for " + pdbID);
            }
        } else {
            Set<String> unsavedAuthChains = new LinkedHashSet<>(requestedAuthChains);
            unsavedAuthChains.removeAll(savedAuthChains);
            if (!unsavedAuthChains.isEmpty()) {
                throw new IOException("Requested auth chains were found in the BeEM mapping but were not retained "
                        + "as RNA chains by BioJava for " + pdbID + ": " + unsavedAuthChains);
            }
        }

        logger.info("Completed BeEM bundle filtering for " + pdbID + "; saved auth chains: " + savedAuthChains);
    }

    private Set<String> parseRequestedAuthChains(String chainFilter) throws IOException {
        if (chainFilter.equals("*")) {
            return null;
        }

        Set<String> requestedAuthChains = new LinkedHashSet<>();
        for (String chain : chainFilter.split(";")) {
            String trimmed = chain.trim();
            if (!trimmed.isEmpty()) {
                requestedAuthChains.add(trimmed);
            }
        }
        if (requestedAuthChains.isEmpty()) {
            throw new IOException("The auth chain filter is empty");
        }
        return requestedAuthChains;
    }

    private void save(Structure f, Path preprocessedFolder, String pdbID, int model,
                      boolean caseConflict) throws Exception {
        // A legacy PDB chain corresponds to the auth chain used in the CSV input.
        var chain = f.getChains().getFirst();
        var chainId = chain.getName() == null || chain.getName().isBlank()
                ? chain.getId()
                : chain.getName();
        var name = new PreprocessedStructureName(pdbID, chainId, model);
        var dst = preprocessedFolder.resolve(caseConflict ? name.disambiguatedBaseName() : name.baseName());
        bioJavaController.save(f, dst);
        logger.info("Saved filtered RNA structure for " + pdbID + ": auth chain " + chainId
                + ", source PDB " + pdbID + ", output base path " + dst);
    }

    private void save(Structure structure, Path preprocessedFolder, String pdbID,
                      String originalAuthChain, String bundleChain, String bundleFile, int model,
                      boolean caseConflict) throws Exception {
        // Keep the BeEM one-character chain inside the PDB, but use the original auth chain in the output name.
        var name = new PreprocessedStructureName(pdbID, originalAuthChain, model);
        var dst = preprocessedFolder.resolve(caseConflict ? name.disambiguatedBaseName() : name.baseName());
        bioJavaController.save(structure, dst);
        logger.info("Saved filtered RNA structure for " + pdbID + ": auth chain " + originalAuthChain
                + ", bundle chain " + bundleChain + ", source bundle " + bundleFile
                + ", output base path " + dst);
    }

    private void deleteDirectoryRecursively(Path dir) throws IOException {
        if (Files.exists(dir)) {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
            logger.info("Deleted folder: " + dir);
        }
    }

    public boolean dockerImageExists(String imageName) {
        try {
            Process checkImage = new ProcessBuilder("docker", "images", "-q", imageName)
                    .redirectErrorStream(true)
                    .start();

            BufferedReader reader = new BufferedReader(new InputStreamReader(checkImage.getInputStream()));
            String imageId = reader.readLine();
            checkImage.waitFor();
            return imageId != null && !imageId.isEmpty();
        } catch (Exception e) {
            logger.severe("Failed checking image " + imageName + ": " + e.getMessage());
            return false;
        }
    }

    public boolean isX3DNABuildContextAvailable(File dockerFile) {
        if (dockerFile == null) return false;
        File contextDir = dockerFile.getParentFile();
        if (contextDir == null) return false;
        File requiredArchive = new File(contextDir, "dssr-basic-linux-v2.8.1.zip");
        return requiredArchive.isFile();
    }

    public int buildxDockerContainerBy(File dockerFile, String imageName, String imageTag, String containerName) throws IOException, InterruptedException {
        File contextDir = dockerFile.getParentFile();

        // Check if the image already exists
        Process checkImage = new ProcessBuilder("docker", "images", "-q", imageName)
                .redirectErrorStream(true)
                .start();

        BufferedReader reader = new BufferedReader(new InputStreamReader(checkImage.getInputStream()));
        String imageId = reader.readLine();
        checkImage.waitFor();

        if ((imageId == null || imageId.isEmpty()) && !isX3DNABuildContextAvailable(dockerFile)) {
            logger.severe("Skipping X3DNA setup: required archive dssr-basic-linux-v2.8.1.zip is missing in "
                    + contextDir.getAbsolutePath());
            return 0;
        }

        if (imageId == null || imageId.isEmpty()) {
            logger.info("Building " + imageName + " image...");
            // Create buildx builder
            int buildxCreateExitCode = new ProcessBuilder("docker", "buildx", "create", "--use")
                    .inheritIO().start().waitFor();
            if (buildxCreateExitCode != 0) {
                logger.severe("Failed to create buildx builder for " + imageName + ". Exit code: " + buildxCreateExitCode);
                return 0;
            }

            // Build image
            int buildExitCode = new ProcessBuilder(
                    "docker", "buildx", "build",
                    "--platform", "linux/amd64",
                    "-f", dockerFile.getAbsolutePath(),
                    "-t", imageName,
                    "--load",
                    contextDir.getAbsolutePath()
            ).inheritIO().start().waitFor();
            if (buildExitCode != 0) {
                logger.severe("Failed to build image " + imageName + ". Exit code: " + buildExitCode);
                return 0;
            }
            logger.info("Image built: " + imageName);
        } else {
            logger.info("Image " + imageName + " already exists. Skipping build.");
        }

        // Check and remove existing container
        Process checkContainer = new ProcessBuilder("docker", "ps", "-a", "-q", "-f", "name=" + containerName)
                .redirectErrorStream(true)
                .start();

        BufferedReader containerReader = new BufferedReader(new InputStreamReader(checkContainer.getInputStream()));
        String existingContainerId = containerReader.readLine();
        checkContainer.waitFor();

        if (existingContainerId != null && !existingContainerId.isEmpty()) {
            int removeExitCode = new ProcessBuilder("docker", "rm", "-f", containerName)
                    .inheritIO().start().waitFor();
            if (removeExitCode != 0) {
                logger.severe("Failed removing existing container " + containerName + ". Exit code: " + removeExitCode);
                return 0;
            }
        }

        // Run container with shared volume
        int runExitCode = new ProcessBuilder(
                "docker", "run",
                "--platform", "linux/amd64",
                "--name", containerName,
                "-v", sharedFolder.toAbsolutePath() + ":/data",
                "-dit",
                imageName,
                "bash"
        ).inheritIO().start().waitFor();
        if (runExitCode != 0) {
            logger.severe("Failed running container " + containerName + ". Exit code: " + runExitCode);
            return 0;
        }

        logger.info("Container started with shared folder: " + containerName);

        String resolvedContainerId = this.resolveContainerId(containerName);
        if (resolvedContainerId == null) {
            logger.severe("Cannot resolve container ID for " + containerName + " after start.");
            return 0;
        }
        makeDirInContainer(resolvedContainerId, "/data/preprocessed");

        return 1;
    }


}
