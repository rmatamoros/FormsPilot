"""Instalador guiado de FormsPilot: busca el JDK y los jars de Oracle, compila y verifica.

  python instalar.py         paso a paso; Enter acepta lo que se encontró
  python instalar.py --si    no pregunta; usa lo que encuentre (sirve para recompilar)

No descarga nada: los jars de Oracle se copian de las instalaciones de esta máquina.
"""
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

RAIZ = Path(__file__).resolve().parent
JAR = RAIZ / "dist" / "OracleFormsPLSQLExtractor.jar"
CLASE = "oracleformsplsqlextractor.OracleFormsPLSQLExtractor"
EXE = ".exe" if os.name == "nt" else ""


class InstalarError(Exception):
    pass


def preguntar(texto, defecto, validar, auto):
    """Pide una ruta hasta que validar() devuelva algo. Enter acepta el valor por defecto."""
    if auto:
        if defecto:
            return defecto
        raise InstalarError(f"No se encontró: {texto}. Ejecute el instalador sin --si para indicarlo.")
    while True:
        sugerido = f" [{defecto}]" if defecto else ""
        dato = input(f"  {texto}{sugerido}: ").strip().strip('"')
        if not dato and defecto:
            return defecto
        hallado = validar(Path(dato)) if dato else None
        if hallado:
            return hallado
        print("  No se encontró ahí. Intente de nuevo o presione Ctrl+C para salir.")


def confirmar(texto, auto):
    return not auto and input(f"  {texto} (s/n): ").strip().lower() in ("s", "si", "sí")


def jdk_en(carpeta):
    """Carpeta del JDK si contiene javac y jar; acepta también su subcarpeta bin."""
    for c in (carpeta, carpeta.parent):
        if all((c / "bin" / (x + EXE)).is_file() for x in ("java", "javac", "jar")):
            return c
    return None


def version_de(jdk):
    r = subprocess.run([str(jdk / "bin" / ("javac" + EXE)), "-version"], stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, universal_newlines=True)
    return r.stdout.strip()


def buscar_jdk():
    candidatos = []
    if os.environ.get("FORMS_JAVA"):
        candidatos.append(Path(os.environ["FORMS_JAVA"]).parent)
    if os.environ.get("JAVA_HOME"):
        candidatos.append(Path(os.environ["JAVA_HOME"]))
    candidatos += sorted(Path(r"C:\Program Files\Java").glob("jdk1.8*"), reverse=True)
    if shutil.which("javac"):
        candidatos.append(Path(shutil.which("javac")).resolve().parent)
    hallados = [j for j in map(jdk_en, candidatos) if j]
    # Forms trabaja con Java 8: se prefiere ese aunque otro aparezca primero.
    return next((j for j in hallados if " 1.8" in version_de(j)), hallados[0] if hallados else None)


def jar_en(nombre, ruta):
    """El jar indicado, o el que esté en cualquier subcarpeta de la carpeta indicada."""
    if ruta.is_file():
        return ruta if ruta.name.lower() == nombre else None
    return next(iter(sorted(ruta.rglob(nombre))), None) if ruta.is_dir() else None


def java_minimo(jar):
    """Versión de Java que exige el jar, según su primera clase (52 = Java 8, 55 = Java 11)."""
    with zipfile.ZipFile(str(jar)) as z:
        clase = next(n for n in z.namelist() if n.endswith(".class") and not n.startswith("META-INF/")
                     and not n.endswith("module-info.class"))
        return int.from_bytes(z.read(clase)[6:8], "big") - 44


def revisar_java(jar, version):
    minimo = java_minimo(jar)
    if " 1.8" in version and minimo > 8:
        raise InstalarError(f"{jar} exige Java {minimo} y Forms trabaja con Java 8.\n"
                            "Use el de una versión anterior, como SQL Developer 19.1.")


def preparar_jar(nombre, texto, candidatos, version, auto, raiz=RAIZ):
    destino = raiz / "lib" / nombre
    if destino.is_file():
        revisar_java(destino, version)
        print(f"  {nombre}: ya está en lib")
        return
    hallado = next((c for c in candidatos if c.is_file()), None)
    origen = preguntar(texto, hallado, lambda r: jar_en(nombre, r), auto)
    revisar_java(origen, version)
    destino.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(str(origen), str(destino))
    print(f"  {nombre}: copiado de {origen}")


def ejecutar(cmd, que):
    r = subprocess.run([str(c) for c in cmd], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                       universal_newlines=True)
    if r.stdout:
        print(r.stdout, end="" if r.stdout.endswith("\n") else "\n")
    if r.returncode != 0:
        raise InstalarError(f"Falló {que}; revise los mensajes anteriores.")


def compilar(jdk, raiz=RAIZ):
    clases = raiz / "build" / "classes"
    if clases.exists():
        shutil.rmtree(str(clases))
    clases.mkdir(parents=True)
    jars = [raiz / "lib" / "frmjdapi.jar"]
    fuentes = sorted((raiz / "src" / "oracleformsplsqlextractor").glob("*.java"))
    ejecutar([jdk / "bin" / ("javac" + EXE), "-encoding", "UTF-8", "-source", "1.8", "-target", "1.8",
              "-Xlint:-options", "-cp", os.pathsep.join(map(str, jars)), "-d", clases] + fuentes,
             "la compilación")
    manifiesto = raiz / "build" / "manifest.txt"
    manifiesto.write_text("Class-Path: " + " ".join("lib/" + j.name for j in jars) + "\n", encoding="ascii")
    jar_salida = raiz / "dist" / JAR.name
    (jar_salida.parent / "lib").mkdir(parents=True, exist_ok=True)
    ejecutar([jdk / "bin" / ("jar" + EXE), "cfme", jar_salida, manifiesto, CLASE, "-C", clases, "."],
             "la creación del jar")
    for j in jars:
        shutil.copy2(str(j), str(jar_salida.parent / "lib" / j.name))


def verificar(jdk, jar=JAR):
    """Sin un comando válido el jar muestra su ayuda y termina con 2; así se prueba sin tocar módulos."""
    r = subprocess.run([str(jdk / "bin" / ("java" + EXE)), "-jar", str(jar), "ayuda"],
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if b"UnsatisfiedLinkError" in r.stdout:
        raise InstalarError("El jar se creó, pero Java no pudo cargar la biblioteca nativa de Forms (frmjapi).\n"
                            "Agregue la carpeta bin del Oracle Home al PATH, use un Java de los mismos bits que\n"
                            "Forms (32 o 64) y ejecute de nuevo el instalador en una consola nueva.")
    if r.returncode != 2 or b"Uso:" not in r.stdout:
        raise InstalarError("El jar se creó pero no arranca:\n" + r.stdout.decode("utf-8", "replace"))


def revisar_programas():
    pf = [os.environ.get(v, "") for v in ("ProgramFiles", "ProgramFiles(x86)")]
    pf.append(os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs"))
    programas = [
        ("frmcmp", "modificar librerías .pll", None),
        ("WinMergeU", "formstool comparar", os.path.join("WinMerge", "WinMergeU.exe")),
        ("WinSCP.com", "deploy", os.path.join("WinSCP", "WinSCP.com")),
    ]
    for nombre, uso, relativa in programas:
        esta = shutil.which(nombre) or (relativa and any(Path(p, relativa).is_file() for p in pf if p))
        print(f"  {'OK   ' if esta else 'FALTA'} {nombre} (para {uso})")


def main(argv, raiz=RAIZ):
    if argv not in ([], ["--si"]):
        print(__doc__)
        return 2
    auto = bool(argv)

    print("\n1/5  JDK (Java 8)")
    jdk = preguntar("Carpeta del JDK", buscar_jdk(), jdk_en, auto)
    version = version_de(jdk)
    print(f"  {version}: {jdk}")
    if " 1.8" not in version:
        print("  AVISO: Forms trabaja con Java 8; con otra versión puede compilar y luego fallar al abrir módulos.")

    print("\n2/5  Bibliotecas de Oracle")
    homes = [os.environ.get("ORACLE_HOME"), r"C:\Oracle\Middleware\Oracle_Home"]
    preparar_jar("frmjdapi.jar", "Oracle Home de Forms, o ruta de frmjdapi.jar",
                 [Path(h) / "jlib" / "frmjdapi.jar" for h in homes if h], version, auto, raiz)
    print("\n3/5  Compilación")
    compilar(jdk, raiz)
    jar_salida = raiz / "dist" / JAR.name
    print(f"  Creado {jar_salida}")

    print("\n4/5  Verificación")
    verificar(jdk, jar_salida)
    print("  El programa arranca. Falta probarlo con un módulo: formstool list <copia de un módulo>")

    print("\n5/5  Otros programas")
    revisar_programas()

    if raiz != RAIZ:
        # El instalador gráfico compila en una carpeta temporal: estas indicaciones no le aplican.
        return 0

    java = str(jdk / "bin" / ("java" + EXE))
    if os.name == "nt" and os.environ.get("FORMS_JAVA") != java:
        if confirmar(f"¿Guardar FORMS_JAVA={java} para que formstool use este Java?", auto):
            ejecutar(["setx", "FORMS_JAVA", java], "guardar FORMS_JAVA")
            print("  Abra una consola nueva para que tome efecto.")

    print(f"\nListo. Use {raiz / 'python' / 'formstool.bat'}, o agregue esa carpeta al PATH.")
    return 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(errors="replace")
    try:
        sys.exit(main(sys.argv[1:]))
    except InstalarError as ex:
        print(f"\nERROR: {ex}")
        sys.exit(1)
    except (KeyboardInterrupt, EOFError):
        print("\nInstalación cancelada.")
        sys.exit(1)
