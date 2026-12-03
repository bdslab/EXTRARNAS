## What's changed since v1.1.0

- Improved the desktop workflow with editable workspace and CSV paths, clearer import errors, and status messages that explain when a run can start.
- Prefer mmCIF downloads from RCSB PDB and prepare PDB inputs with BeEM. Existing local PDB inputs are still supported.
- Keep author chain IDs that differ only by letter case in separate workspace and output files, including on Windows.
- Map BPSEQ and extended BPSEQ interactions to the chain's reference sequence. Preserve insertion codes in DSSR and FR3D and carry residue mappings through Barnaba.
- Fix parsing for numeric chain IDs in BPNet, modified nucleotides, multiple Sanger annotations in RNAView, and MC-Annotate output.

- Map BPNet and MC-Annotate interactions by author residue number and insertion code, and skip ambiguous BPNet pairs.
- Recognize local structures with alphanumeric IDs of variable length in the workspace and BPSEQ export.

If an older run overwrote a case-distinct chain, re-import both chains and rerun the annotators. Rerun FR3D or Barnaba on structures with insertion codes when using older raw outputs.
