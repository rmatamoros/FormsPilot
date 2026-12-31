"""Línea de comandos de formstool.

  formstool comparar [IZQ DER] [--base CARPETA] [--sin-extraer] [--sin-winmerge]
  formstool extraer CARPETA [CARPETA ...]
  formstool formatear ORIGEN DESTINO [ORIGEN DESTINO ...]
  formstool <comando del jar> ...      list, read, write, create, apply, deploy, ...

Cualquier comando que no sea de formstool se pasa tal cual a OracleFormsPLSQLExtractor.jar.
"""
import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

from . import __version__, jar
from .plsql_format import build_case_map, format_dir

DEFAULT_BASE = r"C:\temp\PLSQL_BLOCK_TEXT"
WINMERGE_CANDIDATES = [
    r"C:\Program Files\WinMerge\WinMergeU.exe",
    r"C:\Program Files (x86)\WinMerge\WinMergeU.exe",
    os.path.expandvars(r"%LOCALAPPDATA%\Programs\WinMerge\WinMergeU.exe"),
]
OWN_COMMANDS = {"comparar", "extraer", "formatear", "-h", "--help", "--version", "ayuda"}


def winmerge_exe():
    env = os.environ.get("WINMERGE")
    for c in ([env] if env else []) + WINMERGE_CANDIDATES:
        if c and Path(c).is_file():
            return c
    return shutil.which("WinMergeU")


def format_pairs(pairs):
    """Formatea cada (origen, destino) con un mismo mapa de mayúsculas para todos,
    así DEV y PROD escriben igual cada identificador. Borra el destino antes."""
    case_map = build_case_map([src for src, _ in pairs])
    fallidos = 0
    for src, dst in pairs:
        if Path(dst).exists():
            shutil.rmtree(dst)
        fallidos += format_dir(str(src), str(dst), case_map)[1]
    return fallidos


def cmd_comparar(a):
    base = Path(a.base)
    izq = Path(a.izq) if Path(a.izq).is_absolute() else base / a.izq
    der = Path(a.der) if Path(a.der).is_absolute() else base / a.der
    if not a.sin_extraer:
        rc = jar.extract_parallel([izq, der])
        if rc != 0:
            print("ERROR: falló la extracción; no se formatea ni se compara.", file=sys.stderr)
            return rc
    izq_fmt = izq.with_name(izq.name + "_FMT")
    der_fmt = der.with_name(der.name + "_FMT")
    fallidos = format_pairs([(izq, izq_fmt), (der, der_fmt)])
    if a.sin_winmerge:
        return 1 if fallidos else 0
    wm = winmerge_exe()
    if not wm:
        print("No se encontró WinMerge (defina WINMERGE). Compare a mano:", izq_fmt, der_fmt)
        return 1
    subprocess.Popen([wm, "/r", "/u", "/dl", izq.name, "/dr", der.name, str(izq_fmt), str(der_fmt)])
    print(f"WinMerge: {izq_fmt}  <->  {der_fmt}")
    return 1 if fallidos else 0


def cmd_extraer(a):
    if len(a.carpetas) == 1:
        return jar.extract(a.carpetas[0])
    return jar.extract_parallel(a.carpetas)


def cmd_formatear(a):
    if len(a.rutas) % 2:
        print("ERROR: formatear recibe pares ORIGEN DESTINO", file=sys.stderr)
        return 2
    pares = list(zip(a.rutas[0::2], a.rutas[1::2]))
    return 1 if format_pairs(pares) else 0


def parser():
    p = argparse.ArgumentParser(
        prog="formstool",
        description="Herramienta para Oracle Forms: extrae con OracleFormsPLSQLExtractor.jar, "
                    "formatea el PL/SQL y compara en WinMerge. Cualquier otro comando "
                    "(list, read, write, create, apply, deploy, ...) se pasa al jar.")
    p.add_argument("--version", action="version", version=f"fmbPilot {__version__}")
    sub = p.add_subparsers(dest="comando", required=True)

    c = sub.add_parser("comparar", help="extrae dos carpetas, las formatea y abre WinMerge")
    c.add_argument("izq", nargs="?", default="DEV", help="carpeta izquierda (por defecto DEV)")
    c.add_argument("der", nargs="?", default="PROD", help="carpeta derecha (por defecto PROD)")
    c.add_argument("--base", default=DEFAULT_BASE, help=f"carpeta de trabajo (por defecto {DEFAULT_BASE})")
    c.add_argument("--sin-extraer", action="store_true", help="no vuelve a extraer, solo formatea y compara")
    c.add_argument("--sin-winmerge", action="store_true", help="no abre WinMerge")
    c.set_defaults(func=cmd_comparar)

    e = sub.add_parser("extraer", help="extrae todos los .fmb, .pll, .mmb y .olb de cada carpeta con el jar (varias carpetas, en paralelo)")
    e.add_argument("carpetas", nargs="+")
    e.set_defaults(func=cmd_extraer)

    f = sub.add_parser("formatear", help="copia carpetas formateando el PL/SQL")
    f.add_argument("rutas", nargs="+", metavar="ORIGEN DESTINO")
    f.set_defaults(func=cmd_formatear)
    return p


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    try:
        if argv and argv[0].lower() not in OWN_COMMANDS:
            return jar.run(argv)
        a = parser().parse_args(argv)
        return a.func(a)
    except jar.JarError as ex:
        print(f"ERROR: {ex}", file=sys.stderr)
        return 1
