"""Ejecuta OracleFormsPLSQLExtractor.jar, que es quien habla con Oracle Forms (JDAPI).

JDAPI solo existe para Java, asi que toda lectura o escritura de .fmb/.pll pasa
por el jar. Las rutas se pueden cambiar con variables de entorno:

  FORMS_JAVA  java.exe a usar (por defecto DEFAULT_JAVA o, si no existe, el java del PATH)
  FORMS_JAR   ruta de OracleFormsPLSQLExtractor.jar (por defecto dist/ de este proyecto)
"""
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

DEFAULT_JAVA = r"C:\Program Files\Java\jdk1.8.0_202\bin\java.exe"
if getattr(sys, "frozen", False):
    PROJECT_DIR = Path(sys.executable).resolve().parent
    DEFAULT_JAR = PROJECT_DIR / "OracleFormsPLSQLExtractor.jar"
else:
    PROJECT_DIR = Path(__file__).resolve().parents[2]
    DEFAULT_JAR = PROJECT_DIR / "dist" / "OracleFormsPLSQLExtractor.jar"
JAVA_OPTIONS = ["-Djavax.accessibility.assistive_technologies="]


class JarError(Exception):
    pass


def java_exe():
    configurado = PROJECT_DIR / "FORMS_JAVA.txt" if getattr(sys, "frozen", False) else None
    java = os.environ.get("FORMS_JAVA")
    if not java and configurado and configurado.is_file():
        java = configurado.read_text(encoding="utf-8").strip()
    java = java or DEFAULT_JAVA
    if Path(java).is_file():
        return java
    found = shutil.which(java) or (None if os.environ.get("FORMS_JAVA") else shutil.which("java"))
    if found:
        return found
    raise JarError(f"No se encontró java: {java} (defina FORMS_JAVA)")


def java_env():
    """Entorno para el jar. El instalador gráfico guarda en FORMS_HOME.txt el Oracle Home elegido;
    su carpeta bin se antepone al PATH del proceso para cargar frmjapi y encontrar frmcmp."""
    env = os.environ.copy()
    configurado = PROJECT_DIR / "FORMS_HOME.txt"
    if getattr(sys, "frozen", False) and configurado.is_file():
        home = configurado.read_text(encoding="utf-8").strip()
        if home:
            env["PATH"] = os.path.join(home, "bin") + os.pathsep + env.get("PATH", "")
    return env


def jar_path():
    jar = Path(os.environ.get("FORMS_JAR") or DEFAULT_JAR)
    if not jar.is_file():
        raise JarError(f"No se encontró el jar: {jar} (defina FORMS_JAR)")
    return jar


def _java_cmd():
    return [java_exe(), *JAVA_OPTIONS, "-jar", str(jar_path())]


def run(args, cwd=None):
    """Ejecuta el jar con los argumentos dados; la salida va directo a la consola.
    Devuelve el código de salida del jar."""
    cmd = _java_cmd() + list(args)
    return subprocess.call(cmd, cwd=cwd, env=java_env())


EXTENSIONES = (".fmb", ".pll", ".mmb", ".olb")


def _modulos(folder):
    folder = Path(folder)
    if not folder.is_dir():
        raise JarError(f"No existe la carpeta: {folder}")
    modulos = sorted(p.name for p in folder.iterdir() if p.suffix.lower() in EXTENSIONES)
    if not modulos:
        raise JarError(f"No hay .fmb, .pll, .mmb ni .olb en {folder}")
    return folder, modulos


def extract(folder):
    """Extracción completa: el jar sin argumentos procesa todos los módulos de la carpeta."""
    folder, modulos = _modulos(folder)
    print(f"Extrayendo {folder}: {', '.join(modulos)}", flush=True)
    return run([], cwd=str(folder))


def extract_parallel(folders):
    """Extrae varias carpetas a la vez, cada una en su propia JVM. La salida del jar de
    cada carpeta va a <carpeta>_extraccion.log, junto a la carpeta. Devuelve el mayor
    código de salida (0 si todas terminaron bien)."""
    validadas = [_modulos(f) for f in folders]   # valida todo antes de lanzar nada
    cmd = _java_cmd()
    env = java_env()
    procesos = []
    inicio = time.monotonic()
    for folder, modulos in validadas:
        log = folder.with_name(folder.name + "_extraccion.log")
        fh = open(log, "wb")
        p = subprocess.Popen(cmd, cwd=str(folder), stdout=fh, stderr=subprocess.STDOUT, env=env)
        procesos.append((folder, log, fh, p))
        print(f"Extrayendo {folder}: {', '.join(modulos)}  (log: {log.name})", flush=True)

    rc_total = 0
    pendientes = list(procesos)
    while pendientes:
        for item in list(pendientes):
            folder, log, fh, p = item
            rc = p.poll()
            if rc is None:
                continue
            fh.close()
            pendientes.remove(item)
            seg = int(time.monotonic() - inicio)
            if rc == 0:
                print(f"  {folder.name} terminó en {seg // 60} min {seg % 60} s", flush=True)
            else:
                rc_total = max(rc_total, rc if rc > 0 else 1)
                print(f"  ERROR: {folder.name} terminó con código {rc}; últimas líneas de {log}:", flush=True)
                lineas = log.read_bytes().decode("cp1252", errors="replace").splitlines()
                for linea in lineas[-15:]:
                    print("    " + linea, flush=True)
        if pendientes:
            time.sleep(1)
    return rc_total
