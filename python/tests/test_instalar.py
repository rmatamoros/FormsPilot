import contextlib
import os
import shutil
import subprocess
import io
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
import instalar
import instalar_gui
import version_exe


class InstalarTest(unittest.TestCase):
    def test_busca_el_jar_por_ruta_o_carpeta(self):
        with tempfile.TemporaryDirectory() as d:
            jar = Path(d, "oracle", "jlib", "frmjdapi.jar")
            jar.parent.mkdir(parents=True)
            jar.touch()
            otro = Path(d, "otro.jar")
            otro.touch()
            self.assertEqual(instalar.jar_en("frmjdapi.jar", jar), jar)
            self.assertEqual(instalar.jar_en("frmjdapi.jar", Path(d)), jar)
            self.assertIsNone(instalar.jar_en("frmjdapi.jar", otro))
            self.assertIsNone(instalar.jar_en("frmjdapi.jar", Path(d, "no_existe")))

    def test_rechaza_jar_para_java_mas_nuevo(self):
        with tempfile.TemporaryDirectory() as d:
            jar = Path(d, "x.jar")
            with zipfile.ZipFile(str(jar), "w") as z:
                z.writestr("a/B.class", bytes.fromhex("cafebabe00000037"))
            self.assertEqual(instalar.java_minimo(jar), 11)
            with self.assertRaises(instalar.InstalarError):
                instalar.revisar_java(jar, "javac 1.8.0_202")
            instalar.revisar_java(jar, "javac 17.0.1")

    def test_sin_preguntar_falla_si_falta_algo(self):
        with self.assertRaises(instalar.InstalarError):
            instalar.preguntar("algo", None, lambda r: r, True)

    def test_informa_lineas_completas_sin_vacias(self):
        lineas = []
        with contextlib.redirect_stdout(instalar_gui._QueueWriter(lineas.append)):
            print("\n1/5  JDK")
            print("  a", "b")
        self.assertEqual(lineas, ["1/5  JDK", "  a b"])

    def test_en_carpeta_temporal_no_sugiere_rutas_que_se_borran(self):
        salida = io.StringIO()
        with tempfile.TemporaryDirectory() as d, \
                patch.multiple(instalar, buscar_jdk=lambda: Path("jdk"), version_de=lambda j: "javac 1.8.0",
                               preparar_jar=lambda *a: None, compilar=lambda *a: None,
                               verificar=lambda *a: None, revisar_programas=lambda: None), \
                contextlib.redirect_stdout(salida):
            self.assertEqual(instalar.main(["--si"], Path(d)), 0)
        self.assertNotIn("formstool.bat", salida.getvalue())

    def test_recurso_de_version_y_tag(self):
        for nombre in version_exe.EJECUTABLES:
            compile(version_exe.recurso(nombre), nombre, "eval")
            self.assertIn(version_exe.__version__, version_exe.recurso(nombre))
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(version_exe.main(["v0.0.0"]), 1)

    @unittest.skipUnless(os.name == "nt", "requiere cmd")
    def test_desinstalar_borra_solo_lo_instalado(self):
        with tempfile.TemporaryDirectory() as d:
            for ajeno in (False, True):
                destino = Path(d, "fmb Pilot (x86)")
                (destino / "lib").mkdir(parents=True)
                for nombre in ("formstool.exe", "OracleFormsPLSQLExtractor.jar", "FORMS_JAVA.txt",
                               "FORMS_HOME.txt", "lib/frmjdapi.jar"):
                    (destino / nombre).touch()
                if ajeno:
                    (destino / "mio.fmb").touch()
                shutil.copy2(str(instalar.RAIZ / "desinstalar.bat"), str(destino))
                r = subprocess.run(f'cmd.exe /c ""{destino / "desinstalar.bat"}" --si"', cwd=str(destino),
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
                self.assertEqual(r.returncode, 0, r.stdout)
                restantes = [p.name for p in destino.iterdir()] if destino.exists() else None
                self.assertEqual(restantes, ["mio.fmb"] if ajeno else None)

    @unittest.skipUnless(os.name == "nt", "requiere cmd")
    def test_desinstalar_no_actua_fuera_de_una_instalacion(self):
        with tempfile.TemporaryDirectory() as d:
            Path(d, "formstool.exe").touch()
            shutil.copy2(str(instalar.RAIZ / "desinstalar.bat"), d)
            r = subprocess.run(["cmd.exe", "/c", str(Path(d, "desinstalar.bat")), "--si"], stdout=subprocess.PIPE)
            self.assertEqual(r.returncode, 1)
            self.assertTrue(Path(d, "formstool.exe").exists())

    @unittest.skipUnless(os.name == "nt", "requiere el registro de Windows")
    def test_actualizar_reemplaza_solo_la_entrada_anterior_de_la_misma_carpeta(self):
        import winreg
        base = r"Software\fmbPilot-pruebas-" + str(os.getpid())
        nueva, anterior = base + r"\nueva", base + r"\anterior"
        self.addCleanup(winreg.DeleteKey, winreg.HKEY_CURRENT_USER, base)
        self.addCleanup(winreg.DeleteKey, winreg.HKEY_CURRENT_USER, nueva)
        with patch.multiple(instalar_gui, CLAVE_DESINSTALAR=nueva, CLAVE_ANTERIOR=anterior):
            with winreg.CreateKey(winreg.HKEY_CURRENT_USER, anterior) as clave:
                winreg.SetValueEx(clave, "InstallLocation", 0, winreg.REG_SZ, r"C:\Forms\Pilot")
            self.assertEqual(instalar_gui.carpeta_por_defecto(), r"C:\Forms\Pilot")
            instalar_gui.registrar_desinstalador(Path(r"C:\otra"))
            self.assertEqual(instalar_gui.carpeta_registrada(anterior), r"C:\Forms\Pilot")
            instalar_gui.registrar_desinstalador(Path(r"c:\forms\pilot"))
            self.assertIsNone(instalar_gui.carpeta_registrada(anterior))
            self.assertEqual(instalar_gui.carpeta_por_defecto(), r"c:\forms\pilot")

    def test_extrae_fuentes_y_rechaza_rutas_fuera_del_destino(self):
        with tempfile.TemporaryDirectory() as d:
            base = Path(d)
            archive = base / "fuentes.zip"
            with zipfile.ZipFile(str(archive), "w") as z:
                z.writestr("fmbPilot/src/oracleformsplsqlextractor/Example.java", "class Example {}")
                z.writestr("fmbPilot/instalar.py", "")
            root = instalar_gui.extraer_fuentes(archive, base / "extraido")
            self.assertEqual(root, (base / "extraido" / "fmbPilot").resolve())

            zip_travesia = base / "travesia.zip"
            with zipfile.ZipFile(str(zip_travesia), "w") as z:
                z.writestr("../fuera.txt", "no")
            with self.assertRaises(instalar.InstalarError):
                instalar_gui.extraer_fuentes(zip_travesia, base / "seguro")
            self.assertFalse((base / "fuera.txt").exists())


if __name__ == "__main__":
    unittest.main()
