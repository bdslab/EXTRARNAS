package it.unicam.cs.bdslab.extrarnas.controller;

import it.unicam.cs.bdslab.extrarnas.parser.listeners.JSON.JSONLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.JSON.JSONParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.barnaba.BarnabaCustomListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.barnaba.BarnabaGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.barnaba.BarnabaGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.bpnet.BpnetGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.bpnet.BpnetGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.bpnet.BpnetParserCustomListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.fred.Fr3dTextGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.fred.Fr3dTextGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.fred.Fr3dTextListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.fred.JSONFr3dListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.mcannotate.McAnnotateCustomListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.mcannotate.McAnnotateGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.mcannotate.McAnnotateGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnapolis.RNApolisCustomListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnapolis.RNApolisGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnapolis.RNApolisGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnaview.RNAviewCustomListener;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnaview.RNAviewGrammarLexer;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.rnaview.RNAviewGrammarParser;
import it.unicam.cs.bdslab.extrarnas.parser.listeners.x3dna.JSONX3dnaListener;
import it.unicam.cs.bdslab.extrarnas.parser.models.AuthorPair;
import it.unicam.cs.bdslab.extrarnas.parser.models.ExtendedRNASecondaryStructure;
import it.unicam.cs.bdslab.extrarnas.parser.models.Pair;
import it.unicam.cs.bdslab.extrarnas.parser.output.RNASecondaryStructurePrinter;
import it.unicam.cs.bdslab.extrarnas.view.utils.TOOL;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.ParseTreeWalker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.stream.Stream;

public class ExtendedBPSEQExportController {

    public static final Logger logger = Logger.getLogger(ExtendedBPSEQExportController.class.getName());

    private static final ExtendedBPSEQExportController instance = new ExtendedBPSEQExportController();
    private final RNASecondaryStructurePrinter printer = new RNASecondaryStructurePrinter();

    private ExtendedBPSEQExportController() {
    }

    public static ExtendedBPSEQExportController getInstance() {
        return instance;
    }

    public int exportForTool(TOOL tool, Path sharedDirectory,
        RNASecondaryStructurePrinter.OutputFormat secondaryStrcutureFormat,
        RNASecondaryStructurePrinter.OutputFormat extendendStructureFormat
    ) throws IOException {
        if (tool == null || sharedDirectory == null) return 0;

        List<ExportItem> structures = loadStructures(tool, sharedDirectory);
        if (structures.isEmpty()) {
            logger.info("No structures found for tool " + tool.getName() + " in " + sharedDirectory);
            return 0;
        }

        Path outputDir = sharedDirectory.resolve("output");
        Files.createDirectories(outputDir);

        int exported = 0;
        for (ExportItem item : structures) {
            logger.info("Exporting structure " + item.baseName() + item.suffix() + " for tool " + tool.getName());
            String outputName = sanitize(item.baseName()) + item.suffix() + "_" + tool.getName();
            if (secondaryStrcutureFormat != null) {
                String content = printer.printCanonicalBPSEQ(item.structure());
                String fileName = outputName + ".bpseq.txt";
                Path outputFile = outputDir.resolve(fileName);
                Files.writeString(outputFile, content, StandardCharsets.UTF_8);
            }
            if (extendendStructureFormat != null) {
                String content = printer.printExtendedBPSEQ(item.structure());
                String fileName = outputName + ".bpseqe.txt";
                Path outputFile = outputDir.resolve(fileName);
                Files.writeString(outputFile, content, StandardCharsets.UTF_8);
            }
            exported++;
        }

        return exported;
    }

    private BioJavaController.FullChainSequence loadFullChainSequence(
            Path sharedDirectory, String baseName) throws IOException {
        var name = PreprocessedStructureName.parse(baseName).orElseThrow(() ->
                new IOException("Expected <ID>_<MODEL>_<CHAIN> with a positive model number: " + baseName));
        String pdbId = name.pdbId();
        Path cifPath = sharedDirectory.resolve(pdbId + ".cif");
        // If the Cif file does not exist and there is no PDB file, we have an error.
        // If the Cif file does not exist but there is a PDB file, we have a manual PDB
        if (!Files.isRegularFile(cifPath) && !Files.exists(sharedDirectory.resolve(pdbId + ".pdb"))) {
            throw new IOException("Cannot find CIF file for " + pdbId + " in " + sharedDirectory);
        } else {
            if (!Files.isRegularFile(cifPath)) {
                logger.warning("CIF file for " + pdbId + " does not exist in " + sharedDirectory
                        + ", but a PDB file exists. Using PDB file instead.");
                cifPath = sharedDirectory.resolve(pdbId + ".pdb");
            }
        }
        return BioJavaController.getInstance().readFullChainSequence(cifPath, name.chain(), name.modelIndex());
    }

    /** Loads the annotation and prepares every structure against its reference sequence. */
    public List<ExportItem> loadStructures(TOOL tool, Path sharedDirectory) throws IOException {
        logger.info("Loading structures for tool " + tool.getName() + " from " + sharedDirectory);
        List<ParsedItem> parsed = switch (tool) {
            case RNAVIEW -> parseRNAView(sharedDirectory.resolve("rnaview-output"));
            case RNAPOLIS_ANNOTATOR -> parseRNApolis(sharedDirectory.resolve("rnapolis-output"));
            case BARNABA -> parseBarnaba(sharedDirectory.resolve("barnaba-output"));
            case BPNET -> parseBPNET(sharedDirectory.resolve("bpnet-output"));
            case FR3D -> parseFR3D(sharedDirectory.resolve("fr3d-output"));
            case X3DNA -> parseX3DNA(sharedDirectory.resolve("x3dna-output"));
            case MC_ANNOTATE -> parseMCAnnotate(sharedDirectory.resolve("mc-annotate-output"));
        };
        List<ExportItem> prepared = new ArrayList<>(parsed.size());
        for (ParsedItem item : parsed) {
            var sequence = loadFullChainSequence(sharedDirectory, item.baseName());
            prepared.add(prepareForExport(tool, item, sequence));
        }
        return prepared;
    }

    private ExportItem prepareForExport(TOOL tool, ParsedItem item, BioJavaController.FullChainSequence sequence)
            throws IOException {
        ExportItem result = switch (item.annotations()) {
            case AuthorAnnotations author -> new ExportItem(item.baseName(), item.suffix(),
                    remapAuthorPairs(tool, author, sequence));
            case IndexedAnnotations indexed -> {
                var ready = new ExportItem(item.baseName(), item.suffix(), indexed.structure(), indexed.barnabaResidues());
                switch (tool) {
                    case RNAPOLIS_ANNOTATOR, RNAVIEW ->
                            ready.structure().remapPositions(sequence::originalIndexForCompactedIndex);
                    case BARNABA -> remapBarnaba(ready, sequence);
                    case FR3D -> {
                        if (!sequence.insertions().isEmpty()) {
                            throw new IOException("FR3D JSON omits insertion codes for " + item.baseName() + "; rerun FR3D.");
                        }
                        ready.structure().remapPositions(sequence::remapSeqId);
                    }
                    default -> throw new IllegalStateException("Unexpected indexed annotations for " + tool);
                }
                yield ready;
            }
        };
        result.structure().setSequence(sequence.sequence());
        return result;
    }

    private ExtendedRNASecondaryStructure remapAuthorPairs(
            TOOL tool, AuthorAnnotations annotations, BioJavaController.FullChainSequence sequence)
            throws IOException {
        var builder = new ExtendedRNASecondaryStructure.Builder();
        try {
            for (AuthorPair pair : annotations.pairs()) {
                if (tool == TOOL.BPNET
                        && (hasAmbiguousBpnetResidue(pair.first(), sequence) || hasAmbiguousBpnetResidue(pair.second(), sequence))) {
                    logger.warning("Skipping BPNet interaction in " + annotations.file() + " ("
                            + pair.first().location() + "; " + pair.second().location()
                            + "): missing insertion code for a residue number with insertions.");
                    continue;
                }
                int first = resolveAuthorResidue(pair.first(), sequence);
                int second = resolveAuthorResidue(pair.second(), sequence);
                // FR3D writes both directions of each interaction.
                if (tool != TOOL.FR3D || first < second) {
                    builder.addPair(new Pair(first, second, pair.first().nucleotide(), pair.second().nucleotide(), pair.type()));
                }
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("Cannot export " + annotations.file() + ": " + ex.getMessage(), ex);
        }
        return builder.build();
    }

    private boolean hasAmbiguousBpnetResidue(AuthorPair.Residue residue, BioJavaController.FullChainSequence sequence) {
        return residue.insertion().isEmpty() && sequence.hasInsertionsAt(residue.number());
    }

    private int resolveAuthorResidue(AuthorPair.Residue residue, BioJavaController.FullChainSequence sequence) {
        try {
            return sequence.remapResidue(residue.number(), residue.insertion());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(residue.location() + ": " + ex.getMessage(), ex);
        }
    }

    private List<ParsedItem> parseRNAView(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        for (Path file : listFiles(TOOL.RNAVIEW, folder, "pdb.out")) {
            var lexer = new RNAviewGrammarLexer(CharStreams.fromPath(file));
            var parser = new RNAviewGrammarParser(new CommonTokenStream(lexer));
            var listener = new RNAviewCustomListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.rnaviewFile());
            result.add(new ParsedItem(baseNameFor(TOOL.RNAVIEW, file), "", listener.getStructure()));
        }
        return result;
    }

    private List<ParsedItem> parseRNApolis(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        for (Path file : listFiles(TOOL.RNAPOLIS_ANNOTATOR, folder, ".3db")) {
            var lexer = new RNApolisGrammarLexer(CharStreams.fromPath(file));
            var parser = new RNApolisGrammarParser(new CommonTokenStream(lexer));
            var listener = new RNApolisCustomListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.rnapolisFile());
            List<ExtendedRNASecondaryStructure> structures = listener.getStructures();
            for (int i = 0; i < structures.size(); i++) {
                String suffix = structures.size() > 1 ? "_" + (i + 1) : "";
                result.add(new ParsedItem(baseNameFor(TOOL.RNAPOLIS_ANNOTATOR, file), suffix, structures.get(i)));
            }
        }
        return result;
    }

    private void remapBarnaba(ExportItem item, BioJavaController.FullChainSequence fullSequence) {
        var residueMap = item.barnabaResidues();
        Map<Integer, Integer> positions = new HashMap<>();
        var structure = item.structure();
        for (var pair : structure.getPairs()) {
            for (int number : new int[]{pair.getPos1(), pair.getPos2()}) {
                positions.computeIfAbsent(number, key -> {
                    var residue = residueMap == null
                            ? new BarnabaCustomListener.PdbResidue(key, "")
                            : residueMap.get(key);
                    if (residue == null || (residueMap == null && fullSequence.hasInsertionsAt(key))) {
                        return -1;
                    }
                    try {
                        return fullSequence.remapResidue(residue.number(), residue.insertion());
                    } catch (IllegalArgumentException e) {
                        return -1;
                    }
                });
            }
        }
        int count = structure.getPairs().size();
        Predicate<Pair> unresolved =
                pair -> positions.get(pair.getPos1()) < 0 || positions.get(pair.getPos2()) < 0;
        structure.getPairs().removeIf(unresolved);
        structure.getCanonical().removeIf(unresolved);
        if (count > structure.getPairs().size()) {
            logger.warning("Skipped " + (count - structure.getPairs().size())
                    + " Barnaba pairs with unresolved residues in " + item.baseName());
        }
        structure.remapPositions(positions::get);
    }

    private List<ParsedItem> parseBarnaba(Path folder) throws IOException {
        String compactSuffix = ".compact.pdb.ANNOTATE.pairing.out";
        Map<String, Path> filesByBaseName = new TreeMap<>();
        for (Path file : listFiles(TOOL.BARNABA, folder, ".ANNOTATE.pairing.out")) {
            String baseName = baseNameFor(TOOL.BARNABA, file);
            if (file.getFileName().toString().endsWith(compactSuffix)) {
                filesByBaseName.put(baseName, file);
            } else {
                filesByBaseName.putIfAbsent(baseName, file);
            }
        }
        List<ParsedItem> result = new ArrayList<>();
        for (var entry : filesByBaseName.entrySet()) {
            Path file = entry.getValue();
            var lexer = new BarnabaGrammarLexer(CharStreams.fromPath(file));
            var parser = new BarnabaGrammarParser(new CommonTokenStream(lexer));
            var listener = new BarnabaCustomListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.barnabaFile());
            var residueMap = file.getFileName().toString().endsWith(compactSuffix) ? listener.getResidueMap() : null;
            result.add(new ParsedItem(entry.getKey(), "", listener.getStructure(), residueMap));
        }
        return result;
    }

    private List<ParsedItem> parseBPNET(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        for (Path file : listFiles(TOOL.BPNET, folder, ".out")) {
            var lexer = new BpnetGrammarLexer(CharStreams.fromPath(file));
            var parser = new BpnetGrammarParser(new CommonTokenStream(lexer));
            var listener = new BpnetParserCustomListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.bpnetFile());
            result.add(new ParsedItem(baseNameFor(TOOL.BPNET, file), "", new AuthorAnnotations(file, listener.getPairs())));
        }
        return result;
    }

    private List<ParsedItem> parseFR3D(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        Set<String> parsed = new HashSet<>();
        for (Path file : listFiles(TOOL.FR3D, folder, "_basepair.txt")) {
            String name = stripSuffixes(file.getFileName().toString(), "_basepair.txt");
            result.add(new ParsedItem(name, "", new AuthorAnnotations(file, parseFr3dText(file))));
            parsed.add(name);
        }
        for (Path file : listFiles(TOOL.FR3D, folder, ".json")) {
            String name = baseNameFor(TOOL.FR3D, file);
            if (parsed.contains(name)) continue;
            var lexer = new JSONLexer(CharStreams.fromPath(file));
            var parser = new JSONParser(new CommonTokenStream(lexer));
            var listener = new JSONFr3dListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.json());
            result.add(new ParsedItem(name, "", listener.getStructure()));
        }
        return result;
    }

    private List<AuthorPair> parseFr3dText(Path file) throws IOException {
        var errors = new BaseErrorListener() {
            @Override
            public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                                    int column, String message, RecognitionException e) {
                throw new IllegalArgumentException("line " + line + ", column " + (column + 1) + ": " + message, e);
            }
        };
        var lexer = new Fr3dTextGrammarLexer(CharStreams.fromPath(file));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        var parser = new Fr3dTextGrammarParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);
        var listener = new Fr3dTextListener();
        try {
            ParseTreeWalker.DEFAULT.walk(listener, parser.fr3dFile());
        } catch (IllegalArgumentException e) {
            throw new IOException("Cannot parse FR3D output " + file + ": " + e.getMessage(), e);
        }
        return listener.getPairs();
    }

    private List<ParsedItem> parseX3DNA(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        for (Path file : listFiles(TOOL.X3DNA, folder, ".json")) {
            var lexer = new JSONLexer(CharStreams.fromPath(file));
            var parser = new JSONParser(new CommonTokenStream(lexer));
            String name = baseNameFor(TOOL.X3DNA, file);
            var listener = new JSONX3dnaListener();
            try {
                ParseTreeWalker.DEFAULT.walk(listener, parser.json());
            } catch (IllegalArgumentException ex) {
                throw new IOException("Cannot export " + file + ": " + ex.getMessage(), ex);
            }
            result.add(new ParsedItem(name, "", new AuthorAnnotations(file, listener.getPairs())));
        }
        return result;
    }

    private List<ParsedItem> parseMCAnnotate(Path folder) throws IOException {
        List<ParsedItem> result = new ArrayList<>();
        for (Path file : listFiles(TOOL.MC_ANNOTATE, folder, ".txt")) {
            var lexer = new McAnnotateGrammarLexer(CharStreams.fromPath(file));
            var parser = new McAnnotateGrammarParser(new CommonTokenStream(lexer));
            var listener = new McAnnotateCustomListener();
            ParseTreeWalker.DEFAULT.walk(listener, parser.mcAnnotateFile());
            result.add(new ParsedItem(baseNameFor(TOOL.MC_ANNOTATE, file), "", new AuthorAnnotations(file, listener.getPairs())));
        }
        return result;
    }

    private List<Path> listFiles(TOOL tool, Path folder, String suffix) throws IOException {
        if (!Files.exists(folder) || !Files.isDirectory(folder)) {
            return List.of();
        }

        try (Stream<Path> stream = Files.list(folder)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(suffix))
                    .filter(p -> !hasReplacement(folder.resolveSibling("preprocessed"), baseNameFor(tool, p)))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
    }

    private String baseNameFor(TOOL tool, Path file) {
        String name = file.getFileName().toString();

        String cleaned = switch (tool) {
            case RNAVIEW -> stripSuffixes(name, ".pdb.out", ".out");
            case RNAPOLIS_ANNOTATOR -> stripSuffixes(name, ".3db");
            case BARNABA -> stripSuffixes(name, ".compact.pdb.ANNOTATE.pairing.out",
                    ".pdb.ANNOTATE.pairing.out", ".cif.ANNOTATE.pairing.out");
            case BPNET -> {
                String bpnetName = stripSuffixes(name, ".out");
                int split = bpnetName.indexOf('.');
                yield split > 0 ? bpnetName.substring(0, split) : bpnetName;
            }
            case FR3D -> stripSuffixes(name, "_basepair.txt", "_basepair.json", ".json");
            case X3DNA -> stripSuffixes(name, "_dssr.json", ".json");
            case MC_ANNOTATE -> stripSuffixes(name, ".txt");
        };
        if (tool == TOOL.FR3D && name.endsWith(".json")) {
            // FR3D appends the chain inside the CIF to the input basename.
            int last = cleaned.lastIndexOf('_');
            if (last > cleaned.indexOf('_')) {
                String inputName = cleaned.substring(0, last);
                Path inputs = file.getParent().resolveSibling("preprocessed");
                if (PreprocessedStructureName.parse(inputName).isPresent()
                        && (Files.isRegularFile(inputs.resolve(inputName + ".cif"))
                        || !Files.isRegularFile(inputs.resolve(cleaned + ".cif")))) {
                    return inputName;
                }
            }
        }
        return cleaned;
    }

    private static String stripSuffixes(String value, String... suffixes) {
        String result = value;
        for (String suffix : suffixes) {
            if (result.endsWith(suffix)) {
                result = result.substring(0, result.length() - suffix.length());
                break;
            }
        }
        return result;
    }

    private boolean hasReplacement(Path inputs, String baseName) {
        return PreprocessedStructureName.parse(baseName)
                .filter(name -> name.baseName().equals(baseName))
                .map(PreprocessedStructureName::disambiguatedBaseName)
                .filter(name -> Files.isRegularFile(inputs.resolve(name + ".pdb"))
                        && Files.isRegularFile(inputs.resolve(name + ".cif")))
                .isPresent();
    }

    private String sanitize(String value) {
        String normalized = Objects.requireNonNullElse(value, "unknown").trim();
        if (normalized.isEmpty()) return "unknown";
        int firstSeparator = normalized.indexOf('_');
        if (firstSeparator > 0) {
            normalized = normalized.substring(0, firstSeparator).toUpperCase(Locale.ROOT)
                    + normalized.substring(firstSeparator);
        }
        return normalized
                .replaceAll("\\s+", "_")
                .replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private sealed interface ParsedAnnotations permits IndexedAnnotations, AuthorAnnotations {
    }

    private record IndexedAnnotations(ExtendedRNASecondaryStructure structure,
                                      Map<Integer, BarnabaCustomListener.PdbResidue> barnabaResidues)
            implements ParsedAnnotations {
    }

    private record AuthorAnnotations(Path file, List<AuthorPair> pairs) implements ParsedAnnotations {
    }

    private record ParsedItem(String baseName, String suffix, ParsedAnnotations annotations) {
        private ParsedItem(String baseName, String suffix, ExtendedRNASecondaryStructure structure) {
            this(baseName, suffix, structure, null);
        }

        private ParsedItem(String baseName, String suffix, ExtendedRNASecondaryStructure structure,
                           Map<Integer, BarnabaCustomListener.PdbResidue> barnabaResidues) {
            this(baseName, suffix, new IndexedAnnotations(structure, barnabaResidues));
        }
    }

    public record ExportItem(String baseName, String suffix, ExtendedRNASecondaryStructure structure,
                             Map<Integer, BarnabaCustomListener.PdbResidue> barnabaResidues) {
        public ExportItem(String baseName, String suffix, ExtendedRNASecondaryStructure structure) {
            this(baseName, suffix, structure, null);
        }
    }
}
