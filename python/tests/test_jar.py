import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from formstool import jar


class JarTest(unittest.TestCase):
    def test_usa_java_configurado_junto_al_ejecutable_empaquetado(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            app_dir = Path(temp_dir)
            java = app_dir / "jdk" / "bin" / "java.exe"
            java.parent.mkdir(parents=True)
            java.touch()
            (app_dir / "FORMS_JAVA.txt").write_text(str(java), encoding="utf-8")

            with patch.object(jar.sys, "frozen", True, create=True), \
                    patch.object(jar, "PROJECT_DIR", app_dir):
                self.assertEqual(jar.java_exe(), str(java))

    def test_antepone_al_path_el_oracle_home_del_ejecutable_empaquetado(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            app_dir = Path(temp_dir)
            (app_dir / "FORMS_HOME.txt").write_text("oracle_home", encoding="utf-8")
            with patch.object(jar, "PROJECT_DIR", app_dir), \
                    patch.dict(jar.os.environ, {"PATH": "previo"}):
                self.assertEqual(jar.java_env()["PATH"], "previo")
                with patch.object(jar.sys, "frozen", True, create=True):
                    self.assertEqual(jar.java_env()["PATH"],
                                     os.path.join("oracle_home", "bin") + os.pathsep + "previo")
                self.assertEqual(jar.os.environ["PATH"], "previo")

    def test_run_desactiva_proveedores_de_accesibilidad_de_java(self):
        with patch.object(jar, "java_exe", return_value="java"), \
                patch.object(jar, "jar_path", return_value=Path("forms.jar")), \
                patch.object(jar.subprocess, "call", return_value=0) as call:
            self.assertEqual(jar.run(["deploy", "form.fmb"]), 0)

        self.assertEqual(
            call.call_args.args[0],
            ["java", "-Djavax.accessibility.assistive_technologies=", "-jar",
             "forms.jar", "deploy", "form.fmb"],
        )

    def test_extract_parallel_desactiva_proveedores_de_accesibilidad_de_java(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            folder = Path(temp_dir, "forms")
            folder.mkdir()
            (folder / "test.fmb").touch()
            process = unittest.mock.Mock()
            process.poll.return_value = 0

            with patch.object(jar, "java_exe", return_value="java"), \
                    patch.object(jar, "jar_path", return_value=Path("forms.jar")), \
                    patch.object(jar.subprocess, "Popen", return_value=process) as popen:
                self.assertEqual(jar.extract_parallel([folder]), 0)

        self.assertEqual(
            popen.call_args.args[0],
            ["java", "-Djavax.accessibility.assistive_technologies=", "-jar", "forms.jar"],
        )

    def test_modulos_incluye_menus_y_librerias_de_objetos(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            for nombre in ("a.fmb", "b.pll", "c.MMB", "d.olb", "e.fmx", "f.txt"):
                Path(temp_dir, nombre).touch()
            self.assertEqual(jar._modulos(temp_dir)[1], ["a.fmb", "b.pll", "c.MMB", "d.olb"])


if __name__ == "__main__":
    unittest.main()
