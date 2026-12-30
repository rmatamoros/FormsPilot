import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
import instalar


class InstalarTest(unittest.TestCase):
    def test_busca_el_jar_por_ruta_o_carpeta(self):
        with tempfile.TemporaryDirectory() as d:
            jar = Path(d, "sqldeveloper", "lib", "dbtools-common.jar")
            jar.parent.mkdir(parents=True)
            jar.touch()
            otro = Path(d, "otro.jar")
            otro.touch()
            self.assertEqual(instalar.jar_en("dbtools-common.jar", jar), jar)
            self.assertEqual(instalar.jar_en("dbtools-common.jar", Path(d)), jar)
            self.assertIsNone(instalar.jar_en("dbtools-common.jar", otro))
            self.assertIsNone(instalar.jar_en("dbtools-common.jar", Path(d, "no_existe")))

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


if __name__ == "__main__":
    unittest.main()
