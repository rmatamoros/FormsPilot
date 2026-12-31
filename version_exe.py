"""Genera en build/ los recursos de versión que PyInstaller incrusta en los ejecutables.

La versión se define solo en python/formstool/__init__.py. Con un argumento comprueba, además,
que el tag del release corresponda a esa versión:  python version_exe.py v1.1.0
"""
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent
sys.path.insert(0, str(RAIZ / "python"))
from formstool import __version__

EJECUTABLES = {
    "formstool": "Herramienta de línea de comandos para Oracle Forms",
    "FormsPilotInstaller": "Instalador de FormsPilot",
}
PLANTILLA = """VSVersionInfo(
  ffi=FixedFileInfo(filevers={numeros}, prodvers={numeros}),
  kids=[
    StringFileInfo([StringTable('0C0A04B0', [
      StringStruct('CompanyName', 'rmatamoros'),
      StringStruct('FileDescription', {descripcion!r}),
      StringStruct('FileVersion', {version!r}),
      StringStruct('InternalName', {nombre!r}),
      StringStruct('LegalCopyright', 'Copyright 2026 rmatamoros. Apache License 2.0'),
      StringStruct('OriginalFilename', {archivo!r}),
      StringStruct('ProductName', 'FormsPilot'),
      StringStruct('ProductVersion', {version!r})])]),
    VarFileInfo([VarStruct('Translation', [0x0C0A, 1200])])
  ]
)
"""


def recurso(nombre):
    numeros = tuple(int(n) for n in __version__.split(".")) + (0,)
    return PLANTILLA.format(numeros=numeros, descripcion=EJECUTABLES[nombre], version=__version__,
                            nombre=nombre, archivo=nombre + ".exe")


def main(argv):
    if argv and argv[0] != "v" + __version__:
        print(f"ERROR: el tag {argv[0]} no corresponde a la versión {__version__}", file=sys.stderr)
        return 1
    (RAIZ / "build").mkdir(exist_ok=True)
    for nombre in EJECUTABLES:
        (RAIZ / "build" / f"version_{nombre}.txt").write_text(recurso(nombre), encoding="utf-8")
    print(__version__)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
