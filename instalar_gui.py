"""Instalador gráfico de fmbPilot para Windows."""
import contextlib
import io
import json
import os
import queue
import shutil
import sys
import tempfile
import threading
import urllib.request
import zipfile
from pathlib import Path
from tkinter import END, Tk, filedialog, messagebox
from tkinter.scrolledtext import ScrolledText
from tkinter.ttk import Button, Entry, Frame, Label, Progressbar

import instalar

sys.path.insert(0, str(instalar.RAIZ / "python"))
from formstool import __version__

REPO_API = f"https://api.github.com/repos/rmatamoros/fmbPilot/releases/tags/v{__version__}"
CLAVE_DESINSTALAR = r"Software\Microsoft\Windows\CurrentVersion\Uninstall\fmbPilot"
# Nombre del proyecto hasta la versión 1.1.0.
CLAVE_ANTERIOR = r"Software\Microsoft\Windows\CurrentVersion\Uninstall\FormsPilot"
JAR_NAME = "OracleFormsPLSQLExtractor.jar"


class _QueueWriter(io.TextIOBase):
    def __init__(self, informar):
        self.informar = informar
        self.pendiente = ""

    def write(self, texto):
        """Informa líneas completas y no vacías: print() escribe el texto y el salto por separado."""
        *lineas, self.pendiente = (self.pendiente + texto).split("\n")
        for linea in lineas:
            if linea.strip():
                self.informar(linea.rstrip())
        return len(texto)


def descargar_fuentes(destino):
    request = urllib.request.Request(REPO_API, headers={"User-Agent": "fmbPilot-Installer"})
    with urllib.request.urlopen(request, timeout=30) as response:
        release = json.loads(response.read().decode("utf-8"))
    with urllib.request.urlopen(release["zipball_url"], timeout=60) as response:
        archive = Path(destino) / "fuentes.zip"
        with archive.open("wb") as output:
            shutil.copyfileobj(response, output)
    return archive


def extraer_fuentes(archivo, destino):
    raiz_destino = Path(destino).resolve()
    with zipfile.ZipFile(str(archivo)) as zip_file:
        for member in zip_file.infolist():
            destino_member = (raiz_destino / member.filename).resolve()
            if os.path.commonpath((str(raiz_destino), str(destino_member))) != str(raiz_destino):
                raise instalar.InstalarError("El ZIP de fuentes contiene una ruta no válida.")
        zip_file.extractall(str(raiz_destino))
    raices = [p.parent for p in raiz_destino.rglob("instalar.py")
              if (p.parent / "src" / "oracleformsplsqlextractor").is_dir()]
    if len(raices) != 1:
        raise instalar.InstalarError("El ZIP descargado no tiene la estructura esperada del proyecto.")
    return raices[0]


def recurso(nombre):
    """Archivo incluido en el instalador empaquetado o, sin empaquetar, junto a este script."""
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent)) / nombre


def carpeta_registrada(clave):
    """Carpeta de la instalación registrada en Windows con esa clave, o None."""
    if os.name != "nt":
        return None
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, clave) as abierta:
            return winreg.QueryValueEx(abierta, "InstallLocation")[0] or None
    except OSError:
        return None


def carpeta_por_defecto():
    """La instalación existente, para actualizarla, o una carpeta nueva del usuario."""
    return (carpeta_registrada(CLAVE_DESINSTALAR) or carpeta_registrada(CLAVE_ANTERIOR)
            or os.path.join(os.environ.get("LOCALAPPDATA", ""), "fmbPilot"))


def registrar_desinstalador(destino):
    """Agrega fmbPilot a «Aplicaciones instaladas» de Windows, solo para el usuario actual."""
    import winreg
    valores = {
        "DisplayName": "fmbPilot",
        "DisplayVersion": __version__,
        "Publisher": "rmatamoros",
        "InstallLocation": str(destino),
        "DisplayIcon": str(destino / "formstool.exe"),
        "UninstallString": f'cmd.exe /c ""{destino / "desinstalar.bat"}""',
        "URLInfoAbout": "https://github.com/rmatamoros/fmbPilot",
    }
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, CLAVE_DESINSTALAR) as clave:
        for nombre, valor in valores.items():
            winreg.SetValueEx(clave, nombre, 0, winreg.REG_SZ, valor)
        for nombre in ("NoModify", "NoRepair"):
            winreg.SetValueEx(clave, nombre, 0, winreg.REG_DWORD, 1)
    # Al actualizar una instalación de FormsPilot se quita su entrada; si está en otra carpeta, se conserva.
    anterior = carpeta_registrada(CLAVE_ANTERIOR)
    if anterior and os.path.normcase(anterior) == os.path.normcase(str(destino)):
        winreg.DeleteKey(winreg.HKEY_CURRENT_USER, CLAVE_ANTERIOR)


def instalar_en(jdk, oracle_home, destino, informar):
    if os.name != "nt":
        raise instalar.InstalarError("El instalador gráfico solo funciona en Windows.")
    jdk = Path(jdk).resolve()
    oracle_home = Path(oracle_home).resolve()
    destino = Path(destino).resolve()
    jar_oracle = oracle_home / "jlib" / "frmjdapi.jar"
    if not instalar.jdk_en(jdk):
        raise instalar.InstalarError(f"No se encontró un JDK válido en {jdk}. Debe contener java, javac y jar.")
    if not jar_oracle.is_file():
        raise instalar.InstalarError(f"No se encontró el archivo de Oracle: {jar_oracle}")

    entorno = os.environ.copy()
    java = jdk / "bin" / "java.exe"
    entorno["FORMS_JAVA"] = str(java)
    entorno["JAVA_HOME"] = str(jdk)
    entorno["ORACLE_HOME"] = str(oracle_home)
    entorno["PATH"] = str(oracle_home / "bin") + os.pathsep + str(jdk / "bin") + os.pathsep + entorno.get("PATH", "")

    informar(f"Descargando de GitHub las fuentes de la versión {__version__}...")
    with tempfile.TemporaryDirectory(prefix="fmbpilot-") as temporal:
        temp = Path(temporal)
        archive = descargar_fuentes(temp)
        source_root = extraer_fuentes(archive, temp / "extraido")
        shutil.copy2(str(jar_oracle), str(source_root / "lib" / "frmjdapi.jar"))
        informar("Fuentes descargados. Compilando...")
        old_environment = os.environ.copy()
        os.environ.update(entorno)
        try:
            with contextlib.redirect_stdout(_QueueWriter(informar)):
                result = instalar.main(["--si"], source_root)
        finally:
            os.environ.clear()
            os.environ.update(old_environment)
        if result:
            raise instalar.InstalarError("La compilación o verificación falló.")

        formstool = recurso("formstool.exe")
        if not formstool.is_file():
            raise instalar.InstalarError("El instalador no incluye formstool.exe.")
        jar_compilado = source_root / "dist" / JAR_NAME
        if not jar_compilado.is_file():
            raise instalar.InstalarError("La compilación no generó el archivo JAR esperado.")

        informar("Copiando los archivos instalados...")
        destino.mkdir(parents=True, exist_ok=True)
        (destino / "lib").mkdir(exist_ok=True)
        shutil.copy2(str(jar_compilado), str(destino / JAR_NAME))
        shutil.copy2(str(source_root / "lib" / "frmjdapi.jar"), str(destino / "lib" / "frmjdapi.jar"))
        shutil.copy2(str(formstool), str(destino / "formstool.exe"))
        (destino / "FORMS_JAVA.txt").write_text(str(java), encoding="utf-8")
        (destino / "FORMS_HOME.txt").write_text(str(oracle_home), encoding="utf-8")
        shutil.copy2(str(recurso("desinstalar.bat")), str(destino / "desinstalar.bat"))
    try:
        registrar_desinstalador(destino)
    except OSError as error:
        informar(f"AVISO: no se pudo agregar a Aplicaciones instaladas ({error}). "
                 "Para desinstalar, ejecute desinstalar.bat.")
    informar(f"Instalación lista. Use {destino / 'formstool.exe'}, o agregue esa carpeta al PATH.")


class InstaladorGrafico:
    def __init__(self):
        self.root = Tk()
        self.root.title(f"Instalar fmbPilot {__version__}")
        self.root.resizable(False, False)
        self.mensajes = queue.Queue()
        self.registro = []
        self._crear_interfaz()
        self.root.after(100, self._leer_mensajes)

    def _crear_interfaz(self):
        contenedor = Frame(self.root, padding=16)
        contenedor.grid(sticky="nsew")
        campos = (
            ("Carpeta del JDK:", "jdk", str(instalar.buscar_jdk() or r"C:\Program Files\Java")),
            ("Oracle Home de Forms:", "oracle", os.environ.get("ORACLE_HOME", r"C:\Oracle\Middleware\Oracle_Home")),
            ("Carpeta de instalación:", "destino", carpeta_por_defecto()),
        )
        self.rutas = {}
        for fila, (etiqueta, nombre, defecto) in enumerate(campos):
            Label(contenedor, text=etiqueta).grid(row=fila, column=0, sticky="w", pady=4)
            entrada = Entry(contenedor, width=54)
            entrada.insert(0, defecto)
            entrada.grid(row=fila, column=1, sticky="ew", padx=8)
            Button(contenedor, text="Examinar...", command=lambda e=entrada: self._examinar(e)).grid(
                row=fila, column=2)
            self.rutas[nombre] = entrada
        self.estado = Label(contenedor, text="Se descargarán las fuentes desde GitHub. fmbPilot se agregará a "
                                             "Aplicaciones instaladas de Windows.")
        self.estado.grid(row=3, column=0, columnspan=3, sticky="w", pady=(12, 4))
        self.progreso = Progressbar(contenedor, mode="indeterminate", length=480)
        self.progreso.grid(row=4, column=0, columnspan=3, sticky="ew", pady=4)
        self.bitacora = ScrolledText(contenedor, width=78, height=10, state="disabled")
        self.bitacora.grid(row=5, column=0, columnspan=3, sticky="ew", pady=4)
        self.boton = Button(contenedor, text="Instalar", command=self._iniciar)
        self.boton.grid(row=6, column=2, sticky="e", pady=(12, 0))

    def _examinar(self, entrada):
        actual = entrada.get()
        elegido = filedialog.askdirectory(initialdir=actual if Path(actual).is_dir() else None)
        if elegido:
            entrada.delete(0, END)
            entrada.insert(0, elegido)

    def _iniciar(self):
        valores = {nombre: entrada.get().strip() for nombre, entrada in self.rutas.items()}
        if not all(valores.values()):
            messagebox.showerror("Faltan datos", "Indique las tres carpetas antes de continuar.")
            return
        destino = Path(valores["destino"])
        archivos_existentes = [destino / nombre for nombre in (JAR_NAME, "formstool.exe", "FORMS_JAVA.txt",
                                                             "FORMS_HOME.txt")]
        if any(p.exists() for p in archivos_existentes) and not messagebox.askyesno(
                "Reemplazar instalación", f"Se reemplazarán los archivos de fmbPilot en:\n{destino}\n¿Continuar?"):
            return
        self.boton.state(["disabled"])
        self.progreso.start(10)
        threading.Thread(target=self._trabajador, args=(valores,), daemon=True).start()

    def _trabajador(self, valores):
        try:
            instalar_en(valores["jdk"], valores["oracle"], valores["destino"],
                        lambda texto: self.mensajes.put(("log", texto)))
            self.mensajes.put(("ok", valores["destino"]))
        except Exception as error:
            self.mensajes.put(("error", str(error)))

    def _leer_mensajes(self):
        try:
            while True:
                tipo, texto = self.mensajes.get_nowait()
                self.estado.configure(text=texto[:110])
                if tipo == "log":
                    self.registro.append(texto)
                    self.bitacora.configure(state="normal")
                    self.bitacora.insert(END, texto + "\n")
                    self.bitacora.see(END)
                    self.bitacora.configure(state="disabled")
                if tipo in ("ok", "error"):
                    self.progreso.stop()
                    self.boton.state(["!disabled"])
                    if tipo == "ok":
                        messagebox.showinfo("fmbPilot instalado", f"Instalación completada en:\n{texto}\n\n"
                                            "Ejecute formstool.exe desde una consola.")
                    else:
                        detalle = "\n".join(self.registro[-12:])
                        messagebox.showerror("Error de instalación", f"{texto}\n\n{detalle}")
        except queue.Empty:
            pass
        self.root.after(100, self._leer_mensajes)

    def ejecutar(self):
        self.root.mainloop()


if __name__ == "__main__":
    InstaladorGrafico().ejecutar()
