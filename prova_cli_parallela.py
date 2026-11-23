"""Esegui dalla shell: python prova_cli_parallela.py"""

from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import subprocess
import tempfile


PROGETTO = Path(__file__).resolve().parent
JAR = PROGETTO / "target" / "EXTRARNAS-cli.jar"
RADICE = PROGETTO / "target" / "prova-parallela"  # --shared-core, uguale per tutti


def esegui(workspace, pdb_id, catena):
    workspace.mkdir()
    csv = workspace / "input.csv"
    csv.write_text(f"id,chain\n{pdb_id},{catena}\n", encoding="utf-8")

    # Usa il PDB locale se disponibile, altrimenti la CLI recupera la struttura.
    pdb_locale = PROGETTO / "TestCli" / f"{pdb_id}.pdb"
    if pdb_locale.is_file():
        shutil.copy2(pdb_locale, workspace)

    comando = [
        "java", "-Dcom.sun.xml.bind.v2.bytecode.ClassTailor.noOptimize=true",
        "-jar", str(JAR),
        "--shared-core", str(RADICE),
        "-o", str(workspace),
        "-i", str(csv),
        "-t", "ra",  # RNApolis
    ]
    log = workspace / "cli.log"
    print(f"Avvio {workspace.name} con {pdb_id},{catena}", flush=True)
    with log.open("w") as file:
        risultato = subprocess.run(comando, cwd=PROGETTO, stdout=file, stderr=subprocess.STDOUT)
    if risultato.returncode:
        raise RuntimeError(f"{workspace.name}: CLI terminata con codice {risultato.returncode}. Vedi {log}")

    output = workspace / "output"
    for suffisso in ("bpseq.txt", "bpseqe.txt"):
        if not any(p.stat().st_size for p in output.glob(f"*.{suffisso}")):
            raise RuntimeError(f"{workspace.name}: manca un risultato {suffisso}. Vedi {log}")
    print(f"Completato {workspace.name}: {output}", flush=True)


if __name__ == "__main__":
    if not JAR.is_file():
        raise SystemExit(f"JAR assente: {JAR}. Compila prima con mvn package.")
    RADICE.mkdir(parents=True, exist_ok=True)
    batch = Path(tempfile.mkdtemp(prefix="batch-", dir=RADICE))
    print(f"Workspace della prova: {batch}", flush=True)

    with ThreadPoolExecutor(max_workers=2) as pool:
        primo = pool.submit(esegui, batch / "job-A", "1YMO", "A")
        secondo = pool.submit(esegui, batch / "job-B", "1YMO", "A")
        primo.result()
        secondo.result()
