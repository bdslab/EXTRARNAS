package it.unicam.cs.bdslab.extrarnas.controller;

import org.biojava.nbio.core.util.FileDownloadUtils;
import org.biojava.nbio.structure.*;
import org.biojava.nbio.structure.io.CifFileReader;
import org.biojava.nbio.structure.io.FileParsingParameters;
import org.biojava.nbio.structure.io.PDBFileReader;

import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class BioJavaController {

    private static final BioJavaController instance = new BioJavaController();
    private final PDBFileReader reader;
    private final CifFileReader cifReader;

    public BioJavaController() {
        FileParsingParameters parameters = new FileParsingParameters();
        parameters.setAlignSeqRes(true);
        reader = new PDBFileReader();
        reader.setFileParsingParameters(parameters);
        cifReader = new CifFileReader();
        cifReader.setFileParsingParameters(parameters);
    }

    public static BioJavaController getInstance() {
        return instance;
    }

    public List<Structure> filterById(Path path, String chainId) throws IOException {
        return filterByModelAndChain(path, chainId, "*").stream()
                .map(FilteredStructure::structure)
                .toList();
    }

    public List<Structure> filterByStar(Path path) throws IOException {
        return filterByModelAndChain(path, "*", "*").stream()
                .map(FilteredStructure::structure)
                .toList();
    }

    public List<FilteredStructure> filterByModelAndChain(Path path, String chainId,
                                                         String modelFilter) throws IOException {
        Structure structure;
        try (InputStream inputStream = Files.newInputStream(path)) {
            structure = reader.getStructure(inputStream);
        }
        var filter = getFilter("*");
        filter = getFilter(chainId);
        Set<Integer> requestedModels = parseModelFilter(modelFilter, structure.nrModels());
        var structures = new ArrayList<FilteredStructure>();
        for (int model = 0; model < structure.nrModels(); model++) {
            if (!requestedModels.contains(model)) {
                continue;
            }
            var chains = structure.getModel(model);
            var conflicts = PreprocessedStructureName.caseConflicts(
                    chains.stream().map(Chain::getName).filter(Objects::nonNull).toList());
            for (Chain chain : chains) {
                if (filter.test(chain)) {
                    StructureImpl singleChainStructure = new StructureImpl();
                    singleChainStructure.addChain(chain);
                    structures.add(new FilteredStructure(singleChainStructure, model, conflicts.contains(chain.getName())));
                }
            }
        }
        return structures;
    }

    static Set<Integer> parseModelFilter(String modelFilter, int modelCount) throws IOException {
        if ("*".equals(modelFilter)) {
            return java.util.stream.IntStream.range(0, modelCount).boxed()
                    .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        }
        Set<Integer> models = new LinkedHashSet<>();
        String numbers = modelFilter == null || modelFilter.isBlank() ? "1" : modelFilter;
        for (String value : numbers.split(";", -1)) {
            try {
                int model = Integer.parseInt(value.trim());
                if (model < 1 || model > modelCount) {
                    throw new IOException("Requested model " + model
                            + " is outside the available range 1-" + modelCount);
                }
                models.add(model - 1);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid model filter: " + value, e);
            }
        }
        if (models.isEmpty()) {
            throw new IOException("The model filter is empty");
        }
        return models;
    }

    public record FilteredStructure(Structure structure, int model, boolean caseConflict) {
        public FilteredStructure(Structure structure, int model) {
            this(structure, model, false);
        }
    }

    public void save(Structure structure, Path dst) throws IOException {
        Path pdbPath = dst.resolveSibling(dst.getFileName() + ".pdb");
        Path cifPath = dst.resolveSibling(dst.getFileName() + ".cif");
        checkFilenameCase(pdbPath);
        checkFilenameCase(cifPath);
        String pdbContent = structure.toPDB();
        String cifContent = structure.toMMCIF().replace(",", ".");
        try (FileWriter writer = new FileWriter(pdbPath.toFile())) {
            writer.write(pdbContent);
        }
        try (FileWriter writer = new FileWriter(cifPath.toFile())) {
            writer.write(cifContent);
        }

    }

    private void checkFilenameCase(Path path) throws IOException {
        if (!Files.exists(path)) return;
        String expected = path.getFileName().toString();
        int chainStart = expected.indexOf('_');
        try (var files = Files.list(path.toAbsolutePath().getParent())) {
            if (files.map(file -> file.getFileName().toString()).anyMatch(actual -> actual.equals(expected)
                    || (chainStart > 0 && actual.equalsIgnoreCase(expected)
                            && actual.substring(chainStart).equals(expected.substring(chainStart))))) {
                return;
            }
        }
        throw new IOException("Cannot save " + path + ": a file with different letter case already exists.");
    }

    public Path downloadPDB(String pdbId, String outputFolderPath) throws StructureException, IOException {
        pdbId = normalizePdbId(pdbId);
        Path outputDirectory = Paths.get(outputFolderPath);
        Files.createDirectories(outputDirectory);
        Path pdbPath = outputDirectory.resolve(pdbId + ".pdb");
        Path cifPath = outputDirectory.resolve(pdbId + ".cif");
        Structure structure = StructureIO.getStructure(pdbId);

        if (!Files.exists(pdbPath)) {
            Files.writeString(pdbPath, structure.toPDB());
        }

        if (!Files.exists(cifPath)) {
            downloadOriginalCif(pdbId, cifPath);
        }
        
        return pdbPath;
    }

    public Path downloadCIF(String pdbId, String outputFolderPath) throws StructureException, IOException {
        pdbId = normalizePdbId(pdbId);
        Path outputDirectory = Paths.get(outputFolderPath);
        Files.createDirectories(outputDirectory);
        Path cifPath = outputDirectory.resolve(pdbId + ".cif");
        if (!Files.exists(cifPath)) {
            downloadOriginalCif(pdbId, cifPath);
        }
        return cifPath;
    }

    private void downloadOriginalCif(String pdbId, Path destination) throws IOException {
        pdbId = normalizePdbId(pdbId);
        if (Files.exists(destination)) {
            validateOriginalCif(destination, pdbId);
            return;
        }

        URL url = URI.create("https://files.rcsb.org/download/" + pdbId + ".cif").toURL();
        Path temporaryFile = Files.createTempFile(
                destination.getParent(), destination.getFileName().toString(), ".download");
        try {
            FileDownloadUtils.downloadFile(url, temporaryFile.toFile());
            validateOriginalCif(temporaryFile, pdbId);
            try {
                Files.move(temporaryFile, destination,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryFile, destination,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temporaryFile);
            throw e;
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    private void validateOriginalCif(Path cifPath, String pdbId) throws IOException {
        String content = Files.readString(cifPath, StandardCharsets.UTF_8);
        if (!content.contains("_entity_poly_seq")) {
            Files.deleteIfExists(cifPath);
            throw new IOException("Original CIF for " + pdbId
                    + " does not contain _entity_poly_seq: " + cifPath);
        }
    }


    private String normalizePdbId(String pdbId) {
        if (pdbId == null) {
            throw new IllegalArgumentException("PDB ID must not be null");
        }
        String normalized = pdbId.toUpperCase(Locale.ROOT).trim();
        if (!normalized.matches("[A-Z0-9]{4}")) {
            throw new IllegalArgumentException(
                    "PDB ID must contain exactly four alphanumeric characters: " + pdbId);
        }
        return normalized;
    }

    public FullChainSequence readFullChainSequence(Path path, String chainId)
            throws IOException {
        return readFullChainSequence(path, chainId, 0);
    }

    public FullChainSequence readFullChainSequence(Path path, String chainId, int model)
            throws IOException {
        if (path.toString().toLowerCase().endsWith(".pdb")) {
            return readFullChainSequenceManualPDB(path, chainId, model);
        }

        Structure structure;
        try (InputStream inputStream = Files.newInputStream(path)) {
            structure = cifReader.getStructure(inputStream);
        }

        for (Chain chain : chainsInModel(structure, model, path)) {
            if (chainId.equals(chain.getName())) {
                List<Group> groups = chain.getSeqResGroups().stream().toList();
                StringBuilder sequence = new StringBuilder(groups.size());
                List<Boolean> modelled = new ArrayList<>(groups.size());
                Map<Integer, Integer> map = new HashMap<>();
                Map<Integer, Map<String, Integer>> insertions = new HashMap<>();
                for (Group group : groups) {
                    int position = modelled.size();
                    sequence.append(group.getChemComp().getOneLetterCode());
                    modelled.add(group.has3D());
                    if (group.has3D()) {
                        recordPosition(group, position, map, insertions);
                    }
                }
                return new FullChainSequence(sequence.toString(), modelled, map, insertions);
            }
        }
        throw new IOException("Chain " + chainId + " was not found in " + path);
    }

    private List<Chain> chainsInModel(Structure structure, int model, Path path) throws IOException {
        if (model < 0 || model >= structure.nrModels()) {
            throw new IOException("Model " + (model + 1) + " is unavailable in " + path);
        }
        return structure.getModel(model);
    }

    private FullChainSequence readFullChainSequenceManualPDB(Path path, String chainId, int model) throws IOException {
        Structure structure;
        try (InputStream inputStream = Files.newInputStream(path)) {
            structure = reader.getStructure(inputStream);
        }
        for (Chain chain : chainsInModel(structure, model, path)) {
            if (chainId.equals(chain.getName())) {
                List<Group> groups = chain.getAtomGroups().stream()
                        .filter(BioJavaController::isPdbSequenceNucleotide)
                        .toList();
                List<Character> sequence = new ArrayList<>(groups.size());
                List<Boolean> modelled = new ArrayList<>(groups.size());
                Map<Integer, Integer> map = new HashMap<>(groups.size());

                Map<Integer, Map<String, Integer>> insertions = new HashMap<>();
                int k = 0;
                for (Group group : groups) {
                    String code = group.getChemComp().getOneLetterCode();
                    sequence.add(code != null && code.length() == 1 && !" ?".contains(code)
                            ? code.charAt(0) : group.getPDBName().charAt(0));
                    modelled.add(group.has3D());
                    recordPosition(group, k++, map, insertions);
                }
                return new FullChainSequence(sequence.stream()
                            .map(Object::toString)
                            .collect(Collectors.joining())
                        , modelled
                        , map, insertions);
            }
        }
        throw new IOException("Chain " + chainId + " was not found in " + path);
    }


    private static boolean isPdbSequenceNucleotide(Group group) {
        if (group.isNucleotide()) return true;
        // BioJava may type a modified polymer residue (e.g. 4PLX GTP) as HETATM.
        String parent = group.getChemComp().getMonNstdParentCompId();
        return parent != null && Set.of("A", "C", "G", "U", "DA", "DC", "DG", "DT").contains(parent);
    }

    private static void recordPosition(Group group, int position, Map<Integer, Integer> map,
                                       Map<Integer, Map<String, Integer>> insertions) {
        var residue = group.getResidueNumber();
        Character code = residue.getInsCode();
        if (code == null || code == ' ') {
            map.put(residue.getSeqNum(), position);
        } else {
            insertions.computeIfAbsent(residue.getSeqNum(), ignored -> new HashMap<>())
                    .put(code.toString(), position);
        }
    }

    public record FullChainSequence(String sequence, List<Boolean> modelled, Map<Integer, Integer> map,
                                    Map<Integer, Map<String, Integer>> insertions) {
        public FullChainSequence(String sequence, List<Boolean> modelled, Map<Integer, Integer> map) {
            this(sequence, modelled, map, Map.of());
        }

        public boolean hasInsertionsAt(int number) {
            return insertions.containsKey(number);
        }

        public int remapResidue(int number, String insertion) {
            Integer position = insertion == null || insertion.isBlank() ? map.get(number)
                    : insertions.getOrDefault(number, Map.of()).get(insertion);
            if (position == null) {
                throw new IllegalArgumentException("Unmapped author residue " + number + (insertion == null || insertion.isBlank() ? "" : "^" + insertion));
            }
            return position;
        }

        public FullChainSequence {
            modelled = List.copyOf(modelled);
            if (sequence.length() != modelled.size()) {
                throw new IllegalArgumentException("Sequence and modelled flags have different lengths");
            }
        }
        public int remapSeqId(int i) {
            return remapResidue(i, "");
        }
        public int originalIndexForCompactedIndex(int compactedIndex) {
            int compacted = 0;
            for (int original = 0; original < modelled.size(); original++) {
                if (modelled.get(original)) {
                    if (compacted == compactedIndex) {
                        return original;
                    }
                    compacted++;
                }
            }
            if (compacted == compactedIndex) {
                return modelled.size() - 1; // allow index at the end of the sequence
            }
            throw new IllegalArgumentException("Compacted index outside modelled sequence: " + compactedIndex);
        }
    }

    private Predicate<Chain> getFilter(String allowedIds) {
        Predicate<Chain> idFilter;
        // accept all ids
        if (allowedIds.equals("*"))
            idFilter = chain -> true; // accept all IDs
            // accept only specified id
        else {
            Set<String> allowedSet = new HashSet<>(List.of(allowedIds.split(";")));
            // check both getName() (auth_asym_id, es. "2") and getId() (label_asym_id, e.g. "C").
            // The mapping/CSV are with auth_asym_id, retrivable with BioJava with getName().
            idFilter = chain -> allowedSet.contains(chain.getName());
        }
        // combine id filter with rna filter
        return idFilter.and(getRNAFilter());
    }

    private Predicate<Chain> getRNAFilter() {
        return chain -> {
            String seq = chain.getAtomSequence().toUpperCase();
            return seq.matches(".*U.*"); // only RNA residues
        };
    }

}
