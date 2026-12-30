import contextlib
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

    def test_extrae_fuentes_y_rechaza_rutas_fuera_del_destino(self):
        with tempfile.TemporaryDirectory() as d:
            base = Path(d)
            archive = base / "fuentes.zip"
            with zipfile.ZipFile(str(archive), "w") as z:
                z.writestr("FormsPilot/src/oracleformsplsqlextractor/Example.java", "class Example {}")
                z.writestr("FormsPilot/instalar.py", "")
            root = instalar_gui.extraer_fuentes(archive, base / "extraido")
            self.assertEqual(root, (base / "extraido" / "FormsPilot").resolve())

            zip_travesia = base / "travesia.zip"
            with zipfile.ZipFile(str(zip_travesia), "w") as z:
                z.writestr("../fuera.txt", "no")
            with self.assertRaises(instalar.InstalarError):
                instalar_gui.extraer_fuentes(zip_travesia, base / "seguro")
            self.assertFalse((base / "fuera.txt").exists())


if __name__ == "__main__":
    unittest.main()
